package ma.parknet.server.network;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import ma.parknet.common.*;
import ma.parknet.server.model.Reservation;
import ma.parknet.server.service.*;

/**
 * Serveur TCP : une connexion persistante par agent, chacune gérée par son propre thread.
 * Protocole : un message JSON par ligne.
 *   agent -> serveur : REGISTER, EVENT, ACK
 *   serveur -> agent : REGISTERED, REJECTED, SET_PLACE, CONTROL
 * Utilisé par les threads tcp-acceptor (boucle accept) et tcp-* (un par agent).
 */
public class TcpServer implements Runnable, AgentGateway {
    private final ServerSocket server;
    private volatile boolean running = true;

    // HashMap protégée par synchronized(connections)
    private final Map<String, AgentHandler> connections = new HashMap<>();

    private volatile ParkingService parkings;
    private volatile ReservationService reservations;

    public TcpServer(int port) throws IOException {
        this.server = new ServerSocket(port);
    }

    public void bind(ParkingService parkings, ReservationService reservations) {
        this.parkings = parkings;
        this.reservations = reservations;
    }

    /** Arrêt propre : stoppe la boucle et ferme le ServerSocket. */
    public void stop() {
        running = false;
        try { server.close(); } catch (IOException ignored) {}
    }

    @Override public void run() {
        Log.info("Serveur TCP à l'écoute sur le port " + server.getLocalPort());
        while (running) {
            try {
                Socket s = server.accept();
                AgentHandler handler = new AgentHandler(s);
                // Un thread dédié par agent connecté — conforme au cours
                Thread t = new Thread(handler, "tcp-" + s.getPort());
                t.start();
            } catch (IOException e) {
                if (running) Log.info("Erreur TCP accept : " + e.getMessage());
            }
        }
        Log.info("Serveur TCP arrêté.");
    }

    @Override public void sendPlaceOrder(String parkingId, String action, int place) throws ServiceException {
        findHandler(parkingId).request(action, place);
    }

    @Override public void sendControl(String parkingId, String action, int seconds) throws ServiceException {
        findHandler(parkingId).send(Json.obj(
                "type", Protocol.TYPE_CONTROL,
                "action", action,
                "seconds", seconds));
    }

    private AgentHandler findHandler(String parkingId) throws ServiceException {
        synchronized (connections) {
            AgentHandler h = connections.get(parkingId);
            if (h == null) throw new ServiceException(503, "L'agent de ce parking n'est pas connecté");
            return h;
        }
    }

    // ---------------------------------------------------------------------------
    // Objet représentant une requête en attente d'ACK de l'agent.
    // Remplace CompletableFuture — utilise wait() / notifyAll() du cours.
    // ---------------------------------------------------------------------------
    private static class AckWaiter {
        final long reqId;
        Map<String, Object> response = null;   // null = pas encore reçu

        AckWaiter(long reqId) { this.reqId = reqId; }
    }

    // ---------------------------------------------------------------------------
    // AgentHandler : gère la connexion TCP d'un agent.
    // Implémente Runnable pour être passé à new Thread() — conforme au cours.
    // ---------------------------------------------------------------------------
    private class AgentHandler implements Runnable {
        private final Socket socket;
        private PrintWriter out;
        private String parkingId;

        // Compteur de requêtes — protégé par synchronized(this)
        private long nextReq = 0;

        // Map des requêtes en attente d'ACK — protégée par synchronized(pending)
        private final Map<Long, AckWaiter> pending = new HashMap<>();

        AgentHandler(Socket socket) { this.socket = socket; }

        /** Envoie un message JSON à l'agent — synchronized pour éviter l'entrelacement. */
        synchronized void send(Map<String, Object> msg) {
            out.println(Json.stringify(msg));
        }

        /**
         * Envoie un ordre SET_PLACE à l'agent et attend son ACK (3 secondes max).
         * Utilise wait() / notifyAll() — conforme au cours.
         * Règle README §6.3 : pas de verrou tenu pendant l'attente réseau.
         */
        void request(String action, int place) throws ServiceException {
            // 1. Générer un identifiant unique pour cette requête
            long id;
            synchronized (this) { id = ++nextReq; }

            // 2. Créer le waiter et l'enregistrer
            AckWaiter waiter = new AckWaiter(id);
            synchronized (pending) { pending.put(id, waiter); }

            try {
                // 3. Envoyer l'ordre à l'agent
                send(Json.obj(
                        "type", Protocol.TYPE_SET_PLACE,
                        "reqId", id,
                        "action", action,
                        "place", place));

                // 4. Attendre la réponse (3 s max) — wait() libère le verrou pendant l'attente
                synchronized (waiter) {
                    long deadline = System.currentTimeMillis() + 3000;
                    while (waiter.response == null) {
                        long remaining = deadline - System.currentTimeMillis();
                        if (remaining <= 0) {
                            close();
                            throw new ServiceException(503, "L'agent ne répond pas, réessayez dans un instant");
                        }
                        try {
                            waiter.wait(remaining);
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            throw new ServiceException(503, "Opération interrompue");
                        }
                    }
                }

                // 5. Vérifier le résultat de l'ACK
                if (!Boolean.TRUE.equals(waiter.response.get("ok")))
                    throw new ServiceException(409, String.valueOf(waiter.response.get("reason")));

            } finally {
                synchronized (pending) { pending.remove(id); }
            }
        }

        /** Boucle principale de la connexion agent — tourne dans son propre thread. */
        @Override public void run() {
            try {
                BufferedReader in = new BufferedReader(
                        new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
                out = new PrintWriter(
                        new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8), true);

                // L'agent a 10 secondes pour s'enregistrer
                socket.setSoTimeout(10_000);
                String first = in.readLine();
                if (first == null || !register(Json.parseObject(first))) return;
                socket.setSoTimeout(0);

                // Boucle principale : lecture des messages de l'agent
                String line;
                while ((line = in.readLine()) != null) {
                    Map<String, Object> msg = Json.parseObject(line);
                    String type = String.valueOf(msg.get("type"));

                    if (Protocol.TYPE_EVENT.equals(type)) {
                        parkings.onAgentEvent(parkingId,
                                String.valueOf(msg.get("event")),
                                String.valueOf(msg.get("message")));

                    } else if (Protocol.TYPE_ACK.equals(type)) {
                        // Débloquer le thread qui attendait cet ACK
                        Object reqIdObj = msg.get("reqId");
                        if (reqIdObj instanceof Number) {
                            long reqId = ((Number) reqIdObj).longValue();
                            AckWaiter waiter;
                            synchronized (pending) { waiter = pending.get(reqId); }
                            if (waiter != null) {
                                synchronized (waiter) {
                                    waiter.response = msg;
                                    waiter.notifyAll();
                                }
                            }
                        }

                    } else {
                        Log.info("Message TCP inconnu : " + line);
                    }
                }

            } catch (IOException | RuntimeException e) {
                Log.info("Connexion " + parkingId + " interrompue : " + e.getMessage());
            } finally {
                if (parkingId != null) {
                    synchronized (connections) { connections.remove(parkingId); }
                    Log.info("Agent " + parkingId + " déconnecté (TCP)");
                }
                // Débloquer tous les threads en attente d'un ACK
                synchronized (pending) {
                    for (AckWaiter waiter : pending.values()) {
                        synchronized (waiter) {
                            waiter.response = new HashMap<>();
                            waiter.notifyAll();
                        }
                    }
                }
                try { socket.close(); } catch (IOException ignored) {}
            }
        }

        private boolean register(Map<String, Object> msg) {
            String id = Json.getString(msg, "parkingId");
            int total = Json.getInt(msg, "totalPlaces", 0);

            // Validation du message REGISTER
            if (!Protocol.TYPE_REGISTER.equals(msg.get("type")) || id == null
                    || !id.matches("[A-Za-z0-9_-]{1,50}") || total < 1 || total > 5000) {
                send(Json.obj("type", Protocol.TYPE_REJECTED, "reason", "Message REGISTER invalide"));
                return false;
            }

            // Vérifier qu'aucun agent avec cet ID n'est déjà connecté
            synchronized (connections) {
                if (connections.containsKey(id)) {
                    send(Json.obj("type", Protocol.TYPE_REJECTED,
                            "reason", "Un agent avec l'identifiant " + id + " est déjà connecté"));
                    return false;
                }
                connections.put(id, this);
            }

            parkingId = id;
            String session = UUID.randomUUID().toString();
            parkings.register(id, Json.getString(msg, "name"), Json.getString(msg, "city"),
                    Json.getString(msg, "address"), total, session);

            // Récupérer les réservations actives pour la resynchronisation
            List<Object> res = new ArrayList<>();
            for (Reservation r : reservations.activeFor(id)) {
                res.add(Json.obj("place", r.place,
                        "state", r.getStatus() == Reservation.Status.IN_USE
                                ? String.valueOf(Protocol.STATE_IN_USE)
                                : String.valueOf(Protocol.STATE_RESERVED)));
            }

            send(Json.obj("type", Protocol.TYPE_REGISTERED, "session", session, "reservations", res));
            Log.info("Agent " + id + " enregistré depuis " + socket.getRemoteSocketAddress());
            return true;
        }

        void close() {
            try { socket.close(); } catch (IOException ignored) {}
        }
    }
}
