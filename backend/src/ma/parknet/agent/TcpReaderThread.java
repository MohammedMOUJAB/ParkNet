package ma.parknet.agent;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import ma.parknet.common.Config;
import ma.parknet.common.Json;
import ma.parknet.common.Log;
import ma.parknet.common.Protocol;

/**
 * Thread « tcp-reader » : maintient la connexion TCP avec le serveur et lit ses messages ligne par ligne.
 * Séquence : connexion, envoi de REGISTER, réception de REGISTERED (session + réservations), puis boucle de lecture.
 * Les ordres SET_PLACE sont appliqués sur ParkingLot et acquittés immédiatement (le serveur attend l'ACK).
 * Si la connexion tombe, la boucle externe se reconnecte, sauf pendant une panne simulée :
 * après 1 s si l'agent était enregistré (le serveur est joignable), après 3 s sinon.
 * À chaque enregistrement, la liste de réservations du serveur fait foi (ParkingLot.sync).
 */
public class TcpReaderThread implements Runnable {
    private static final int CONNECT_TIMEOUT_MS = 3000;
    private static final int REGISTER_TIMEOUT_MS = 10_000;
    /** Serveur injoignable, ou enregistrement refusé : on espace les essais pour ne pas le harceler. */
    private static final int RECONNECT_DELAY_MS = 3000;
    /** Connexion déjà enregistrée, puis fermée (par exemple après un ACK en retard) : le serveur répond, on revient vite. */
    private static final int RECONNECT_AFTER_REGISTERED_MS = 1000;
    private static final int OUTAGE_POLL_MS = 500;

    private final Config config;
    private final String parkingId;
    private final ParkingLot lot;
    private final AgentState state;
    private final EventOutbox outbox;
    private final TcpLink link;
    private final AgentCommands commands;

    public TcpReaderThread(Config config, String parkingId, ParkingLot lot, AgentState state,
                           EventOutbox outbox, TcpLink link, AgentCommands commands) {
        this.config = config;
        this.parkingId = parkingId;
        this.lot = lot;
        this.state = state;
        this.outbox = outbox;
        this.link = link;
        this.commands = commands;
    }

    @Override
    public void run() {
        while (state.isRunning()) {
            if (state.isInOutage()) {
                if (!state.pause(OUTAGE_POLL_MS)) return;
                continue;
            }
            runOneConnection();
            long delay = reconnectDelayMs();   // à lire avant d'effacer la session
            state.setSession(null);
            link.close();
            if (!state.pause(delay)) return;
        }
    }

    private void runOneConnection() {
        String host = config.str("server.host", "127.0.0.1");
        int port = config.integer("server.tcp.port", 9001);
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), CONNECT_TIMEOUT_MS);
            BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
            link.attach(socket);
            socket.setSoTimeout(REGISTER_TIMEOUT_MS);
            link.send(buildRegister());
            String line;
            while ((line = in.readLine()) != null) {
                handle(Json.parseObject(line), socket);
            }
            Log.info("Connexion TCP fermée par le serveur");
        } catch (IOException | RuntimeException e) {
            if (!state.isInOutage()) Log.info("Connexion TCP interrompue (" + e.getMessage() + "), nouvel essai dans "
                    + reconnectDelayMs() / 1000 + " s");
        }
    }

    /** Une session en cours veut dire que l'agent était enregistré : le serveur répond, on revient vite. */
    private int reconnectDelayMs() {
        return state.getSession() != null ? RECONNECT_AFTER_REGISTERED_MS : RECONNECT_DELAY_MS;
    }

    private Map<String, Object> buildRegister() {
        return Json.obj("type", Protocol.TYPE_REGISTER,
                "parkingId", parkingId,
                "name", config.str("parking.name", parkingId),
                "city", config.str("parking.city", ""),
                "address", config.str("parking.address", ""),
                "totalPlaces", lot.total());
    }

    private void handle(Map<String, Object> message, Socket socket) throws IOException {
        String type = Json.getString(message, "type");
        if (type == null) {
            Log.info("Message sans type ignoré : " + message);
            return;
        }
        switch (type) {
            case Protocol.TYPE_REGISTERED -> onRegistered(message, socket);
            case Protocol.TYPE_REJECTED -> {
                Log.info("Enregistrement refusé : " + message.get("reason"));
                socket.close();
            }
            case Protocol.TYPE_SET_PLACE -> onSetPlace(message);
            case Protocol.TYPE_CONTROL -> commands.execute(Json.getString(message, "action"), Json.getInt(message, "seconds", 0));
            default -> Log.info("Message inconnu : " + message);
        }
    }

    private void onRegistered(Map<String, Object> message, Socket socket) throws IOException {
        lot.sync(parseReservations(message.get("reservations")));
        socket.setSoTimeout(0);
        state.setSession(Json.getString(message, "session"));
        link.markReady();
        Log.info("Enregistré auprès du serveur central en tant que " + parkingId);
    }

    /** Ignore les entrées mal formées au lieu de faire tomber la connexion. */
    private Map<Integer, Character> parseReservations(Object raw) {
        Map<Integer, Character> reservations = new HashMap<>();
        if (!(raw instanceof List<?> list)) return reservations;
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> entry)) continue;
            Object place = entry.get("place");
            Object stateCode = entry.get("state");
            if (place instanceof Number n && stateCode instanceof String s && s.length() == 1) {
                reservations.put(n.intValue(), s.charAt(0));
            }
        }
        return reservations;
    }

    private void onSetPlace(Map<String, Object> message) {
        String action = Json.getString(message, "action");
        int place = Json.getInt(message, "place", -1);
        String error = lot.apply(action, place);
        Log.info("Ordre " + action + " place " + place + " -> " + (error == null ? "OK" : error));
        link.send(Json.obj("type", Protocol.TYPE_ACK,
                "reqId", message.get("reqId"),
                "ok", error == null,
                "reason", error));
        outbox.reportFullTransition(lot);
    }
}
