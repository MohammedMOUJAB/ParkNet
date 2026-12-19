package ma.parknet.agent;

import ma.parknet.common.*;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.*;

/**
 * Agent de gestion d'un parking. Threads utilisés :
 *   - simulation  : entrées / sorties de véhicules (capteurs simulés)
 *   - udp-sender  : envoi périodique de l'état au serveur (UDP)
 *   - tcp-reader  : connexion TCP, réception des ordres du serveur, reconnexion automatique
 *   - tcp-writer  : envoi des événements placés dans une file bloquante (TCP)
 *   - main        : console de commandes
 */
public class ParkingAgent {
    private final Config cfg;
    private final String id;
    private final ParkingLot lot;
    private final BlockingQueue<Map<String, Object>> outbox = new LinkedBlockingQueue<>(5000);
    private final Random random = new Random();

    private volatile boolean running = true;
    private volatile long outageUntil = 0;      // fin de la panne simulée (ms)
    private volatile String session = null;     // jeton attribué par le serveur
    private volatile Socket socket = null;
    private volatile PrintWriter out = null;
    private volatile double target;             // taux d'occupation visé par la simulation
    private boolean wasFull = false;

    public ParkingAgent(Config cfg) {
        this.cfg = cfg;
        this.id = cfg.str("parking.id", "PARKING_01");
        this.lot = new ParkingLot(cfg.integer("parking.places", 100));
        this.target = cfg.decimal("sim.target", 0.6);
        int initial = (int) (lot.total() * target);
        for (int i = 0; i < initial; i++) lot.occupyRandom();
    }

    private boolean inOutage() { return System.currentTimeMillis() < outageUntil; }

    public void start() {
        spawn("simulation", this::simulationLoop);
        spawn("udp-sender", this::udpLoop);
        spawn("tcp-reader", this::tcpReaderLoop);
        spawn("tcp-writer", this::tcpWriterLoop);
    }

    private void spawn(String name, Runnable r) {
        Thread t = new Thread(r, name);
        t.setDaemon(true);
        t.start();
    }

    private void simulationLoop() {
        int interval = cfg.integer("sim.interval.ms", 1500);
        double anomalyRate = cfg.decimal("sim.anomaly.probability", 0.003);
        while (running) {
            sleep(interval / 2 + random.nextInt(interval));
            double rate = 1 - lot.count('F') / (double) lot.total();
            double pEntry = Math.max(0.05, Math.min(0.95, 0.5 + (target - rate) * 3));
            int moves = Math.abs(target - rate) > 0.15 ? Math.max(2, lot.total() / 15) : 1;
            for (int m = 0; m < moves; m++) {
                if (random.nextDouble() < pEntry) {
                    int p = lot.occupyRandom();
                    if (p > 0) event("ENTRY", "Entrée d'un véhicule, place " + p);
                } else {
                    int p = lot.freeRandom();
                    if (p > 0) event("EXIT", "Sortie d'un véhicule, place " + p);
                }
                checkFull();
            }
            if (random.nextDouble() < anomalyRate) {
                event("ANOMALY", "Capteur défaillant détecté sur la place " + (1 + random.nextInt(lot.total())));
            }
        }
    }

    /** Détecte les transitions « complet » / « de nouveau disponible ». */
    private synchronized void checkFull() {
        boolean full = lot.count('F') == 0;
        if (full && !wasFull) event("FULL", "Le parking est complet");
        if (!full && wasFull) event("SPACE_AVAILABLE", "Des places sont de nouveau disponibles");
        wasFull = full;
    }

    private void event(String type, String message) {
        outbox.offer(Json.obj("type", "EVENT", "event", type, "message", message));
    }

    private void udpLoop() {
        int interval = cfg.integer("udp.interval.ms", 2000);
        long seq = 0;
        try (DatagramSocket udp = new DatagramSocket()) {
            while (running) {
                String s = session;
                if (s != null && !inOutage()) {
                    String places = lot.snapshot();
                    int free = 0, reserved = 0;
                    for (char c : places.toCharArray()) {
                        if (c == 'F') free++;
                        else if (c == 'R') reserved++;
                    }
                    String json = Json.stringify(Json.obj(
                            "parkingId", id,
                            "totalPlaces", places.length(),
                            "occupiedPlaces", places.length() - free - reserved,
                            "availablePlaces", free,
                            "reservedPlaces", reserved,
                            "timestamp", LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS).toString(),
                            "session", s, "seq", ++seq, "places", places));
                    byte[] data = json.getBytes(StandardCharsets.UTF_8);
                    try {
                        udp.send(new DatagramPacket(data, data.length,
                                InetAddress.getByName(cfg.str("server.host", "127.0.0.1")),
                                cfg.integer("server.udp.port", 9000)));
                    } catch (IOException e) {
                        Log.info("Envoi UDP impossible : " + e.getMessage());
                    }
                }
                sleep(interval);
            }
        } catch (SocketException e) {
            Log.info("Socket UDP indisponible : " + e.getMessage());
        }
    }

    private void tcpReaderLoop() {
        while (running) {
            if (inOutage()) { sleep(500); continue; }
            try (Socket s = new Socket()) {
                s.connect(new InetSocketAddress(cfg.str("server.host", "127.0.0.1"),
                        cfg.integer("server.tcp.port", 9001)), 3000);
                BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
                PrintWriter w = new PrintWriter(new OutputStreamWriter(s.getOutputStream(), StandardCharsets.UTF_8), true);
                socket = s;
                w.println(Json.stringify(Json.obj("type", "REGISTER",
                        "parkingId", id,
                        "name", cfg.str("parking.name", id),
                        "city", cfg.str("parking.city", ""),
                        "address", cfg.str("parking.address", ""),
                        "totalPlaces", lot.total())));
                String line;
                while ((line = in.readLine()) != null) handle(Json.parseObject(line), w);
                Log.info("Connexion TCP fermée");
            } catch (IOException | RuntimeException e) {
                if (!inOutage()) Log.info("Serveur injoignable (" + e.getMessage() + "), nouvel essai dans 3 s");
            }
            out = null;
            session = null;
            socket = null;
            sleep(3000);
        }
    }

    @SuppressWarnings("unchecked")
    private void handle(Map<String, Object> msg, PrintWriter w) {
        switch (String.valueOf(msg.get("type"))) {
            case "REGISTERED" -> {
                Map<Integer, Character> res = new HashMap<>();
                for (Object o : (List<Object>) msg.get("reservations")) {
                    Map<String, Object> r = (Map<String, Object>) o;
                    res.put(Json.getInt(r, "place", -1), Json.getString(r, "state").charAt(0));
                }
                lot.sync(res);
                out = w;
                session = Json.getString(msg, "session");
                Log.info("Enregistré auprès du serveur central en tant que " + id);
            }
            case "REJECTED" -> Log.info("Enregistrement refusé : " + msg.get("reason"));
            case "SET_PLACE" -> {
                String action = Json.getString(msg, "action");
                int place = Json.getInt(msg, "place", -1);
                String error = lot.apply(action, place);
                Log.info("Ordre " + action + " place " + place + " -> " + (error == null ? "OK" : error));
                synchronized (w) {
                    w.println(Json.stringify(Json.obj("type", "ACK", "reqId", msg.get("reqId"),
                            "ok", error == null, "reason", error)));
                }
                checkFull();
            }
            case "CONTROL" -> control(Json.getString(msg, "action"), Json.getInt(msg, "seconds", 30));
            default -> Log.info("Message inconnu : " + msg);
        }
    }

    private void tcpWriterLoop() {
        Map<String, Object> pending = null;
        while (running) {
            try {
                if (pending == null) pending = outbox.take();
                PrintWriter w = out;
                if (w == null || inOutage()) { sleep(300); continue; }  // conservé jusqu'à la reconnexion
                boolean failed;
                synchronized (w) {
                    w.println(Json.stringify(pending));
                    failed = w.checkError();
                }
                if (failed) sleep(300); else pending = null;
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    private void control(String action, int seconds) {
        switch (action) {
            case "OUTAGE" -> {
                outageUntil = System.currentTimeMillis() + seconds * 1000L;
                Log.info("*** Panne de communication simulée pendant " + seconds + " s ***");
                Socket s = socket;
                if (s != null) try { s.close(); } catch (IOException ignored) {}
            }
            case "ANOMALY" -> event("ANOMALY", "Anomalie déclenchée manuellement (barrière bloquée)");
            case "FILL" -> { target = 1.2; Log.info("Simulation : remplissage du parking"); }
            case "EMPTY" -> { target = 0.15; Log.info("Simulation : vidage du parking"); }
            case "AUTO" -> { target = cfg.decimal("sim.target", 0.6); Log.info("Simulation : mode normal"); }
            default -> Log.info("Commande inconnue : " + action);
        }
    }

    private void console() {
        System.out.println("Commandes : status | panne [secondes] | anomalie | remplir | vider | auto | quitter");
        Scanner sc = new Scanner(System.in);
        while (sc.hasNextLine()) {
            String[] a = sc.nextLine().trim().split("\\s+");
            switch (a[0].toLowerCase()) {
                case "" -> {}
                case "status" -> Log.info(id + " : " + lot.count('F') + "/" + lot.total() + " places libres, "
                        + lot.count('R') + " réservées, serveur " + (session != null ? "connecté" : "déconnecté"));
                case "panne" -> {
                    int sec = 30;
                    if (a.length > 1) try { sec = Integer.parseInt(a[1]); } catch (NumberFormatException ignored) {}
                    control("OUTAGE", sec);
                }
                case "anomalie" -> control("ANOMALY", 0);
                case "remplir" -> control("FILL", 0);
                case "vider" -> control("EMPTY", 0);
                case "auto" -> control("AUTO", 0);
                case "quitter" -> { running = false; return; }
                default -> System.out.println("Commande inconnue");
            }
        }
        // Pas de console (lancé en arrière-plan) : on garde l'agent en vie.
        while (running) sleep(60_000);
    }

    private static void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 1) {
            System.out.println("Usage : java -cp out ma.parknet.agent.ParkingAgent config/agents/parking01.properties");
            return;
        }
        ParkingAgent agent = new ParkingAgent(new Config(args[0]));
        agent.start();
        agent.console();
    }
}
