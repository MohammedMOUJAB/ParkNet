package ma.parknet.server.network;

import ma.parknet.common.*;
import ma.parknet.server.model.Reservation;
import ma.parknet.server.service.*;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Serveur TCP : une connexion persistante par agent, chacune gérée par son propre thread.
 * Protocole : un message JSON par ligne.
 *   agent -> serveur : REGISTER, EVENT, ACK
 *   serveur -> agent : REGISTERED, REJECTED, SET_PLACE, CONTROL
 */
public class TcpServer implements Runnable, AgentGateway {
    private final ServerSocket server;
    private final ExecutorService pool = Executors.newCachedThreadPool();
    private final Map<String, Connection> connections = new ConcurrentHashMap<>();
    private volatile ParkingService parkings;
    private volatile ReservationService reservations;

    public TcpServer(int port) throws IOException {
        this.server = new ServerSocket(port);
    }

    public void bind(ParkingService parkings, ReservationService reservations) {
        this.parkings = parkings;
        this.reservations = reservations;
    }

    @Override public void run() {
        Log.info("Serveur TCP à l'écoute sur le port " + server.getLocalPort());
        while (!server.isClosed()) {
            try {
                Socket s = server.accept();
                pool.execute(() -> new Connection(s).serve());
            } catch (IOException e) {
                Log.info("Erreur TCP accept : " + e.getMessage());
            }
        }
    }

    @Override public void setPlace(String parkingId, String action, int place) throws ServiceException {
        connection(parkingId).request(action, place);
    }

    @Override public void control(String parkingId, String action, int seconds) throws ServiceException {
        connection(parkingId).send(Json.obj("type", "CONTROL", "action", action, "seconds", seconds));
    }

    private Connection connection(String parkingId) throws ServiceException {
        Connection c = connections.get(parkingId);
        if (c == null) throw new ServiceException(503, "L'agent de ce parking n'est pas connecté");
        return c;
    }

    private class Connection {
        private final Socket socket;
        private PrintWriter out;
        private String parkingId;
        private final AtomicLong nextReq = new AtomicLong();
        private final Map<Long, CompletableFuture<Map<String, Object>>> pending = new ConcurrentHashMap<>();

        Connection(Socket socket) { this.socket = socket; }

        synchronized void send(Map<String, Object> msg) {
            out.println(Json.stringify(msg));
        }

        void request(String action, int place) throws ServiceException {
            long id = nextReq.incrementAndGet();
            CompletableFuture<Map<String, Object>> f = new CompletableFuture<>();
            pending.put(id, f);
            try {
                send(Json.obj("type", "SET_PLACE", "reqId", id, "action", action, "place", place));
                Map<String, Object> ack = f.get(3, TimeUnit.SECONDS);
                if (!Boolean.TRUE.equals(ack.get("ok"))) throw new ServiceException(409, String.valueOf(ack.get("reason")));
            } catch (TimeoutException | ExecutionException e) {
                close();   // état incertain : on force une reconnexion, donc une resynchronisation
                throw new ServiceException(503, "L'agent ne répond pas, réessayez dans un instant");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new ServiceException(503, "Opération interrompue");
            } finally {
                pending.remove(id);
            }
        }

        void serve() {
            Thread.currentThread().setName("tcp-" + socket.getPort());
            try (socket) {
                BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
                out = new PrintWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8), true);
                socket.setSoTimeout(10_000);
                String first = in.readLine();
                if (first == null || !register(Json.parseObject(first))) return;
                socket.setSoTimeout(0);
                String line;
                while ((line = in.readLine()) != null) {
                    Map<String, Object> msg = Json.parseObject(line);
                    switch (String.valueOf(msg.get("type"))) {
                        case "EVENT" -> parkings.onAgentEvent(parkingId, String.valueOf(msg.get("event")), String.valueOf(msg.get("message")));
                        case "ACK" -> {
                            Object id = msg.get("reqId");
                            CompletableFuture<Map<String, Object>> f = id instanceof Number n ? pending.get(n.longValue()) : null;
                            if (f != null) f.complete(msg);
                        }
                        default -> Log.info("Message TCP inconnu : " + line);
                    }
                }
            } catch (IOException | RuntimeException e) {
                Log.info("Connexion " + parkingId + " interrompue : " + e.getMessage());
            } finally {
                if (parkingId != null) {
                    connections.remove(parkingId, this);
                    Log.info("Agent " + parkingId + " déconnecté (TCP)");
                }
                for (CompletableFuture<?> f : pending.values()) f.completeExceptionally(new IOException("Connexion fermée"));
            }
        }

        private boolean register(Map<String, Object> msg) {
            String id = Json.getString(msg, "parkingId");
            int total = Json.getInt(msg, "totalPlaces", 0);
            if (!"REGISTER".equals(msg.get("type")) || id == null || !id.matches("[A-Za-z0-9_-]{1,50}") || total < 1 || total > 5000) {
                send(Json.obj("type", "REJECTED", "reason", "Message REGISTER invalide"));
                return false;
            }
            if (connections.putIfAbsent(id, this) != null) {
                send(Json.obj("type", "REJECTED", "reason", "Un agent avec l'identifiant " + id + " est déjà connecté"));
                return false;
            }
            parkingId = id;
            String session = UUID.randomUUID().toString();
            parkings.register(id, Json.getString(msg, "name"), Json.getString(msg, "city"),
                    Json.getString(msg, "address"), total, session);
            List<Object> res = new ArrayList<>();
            for (Reservation r : reservations.activeFor(id)) {
                res.add(Json.obj("place", r.place, "state", r.getStatus() == Reservation.Status.IN_USE ? "U" : "R"));
            }
            send(Json.obj("type", "REGISTERED", "session", session, "reservations", res));
            Log.info("Agent " + id + " enregistré depuis " + socket.getRemoteSocketAddress());
            return true;
        }

        void close() {
            try { socket.close(); } catch (IOException ignored) {}
        }
    }
}
