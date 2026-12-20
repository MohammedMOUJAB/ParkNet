package ma.parknet.agent;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import ma.parknet.common.Config;
import ma.parknet.common.Log;

/**
 * Point d'entrée de l'agent : lit la configuration, crée l'état partagé et lance les threads.
 *
 * Threads : simulation, udp-sender, tcp-reader, tcp-writer (daemon), et main (console).
 * Données partagées : ParkingLot (synchronized), AgentState (volatile), EventOutbox et TcpLink (moniteurs).
 *
 * Usage : java -cp out ma.parknet.agent.ParkingAgent config/agents/parking01.properties
 */
public class ParkingAgent {
    private static final int MAX_PLACES = 5000;
    private static final String ID_PATTERN = "[A-Za-z0-9_-]{1,50}";
    private static final int OUTBOX_CAPACITY = 500;

    private final String parkingId;
    private final ParkingLot lot;
    private final AgentState state;
    private final EventOutbox outbox = new EventOutbox(OUTBOX_CAPACITY);
    private final TcpLink link = new TcpLink();
    private final AgentCommands commands;
    private final Config config;
    private final List<Thread> threads = new ArrayList<>();

    public ParkingAgent(Config config) {
        this.config = config;
        this.parkingId = config.str("parking.id", "PARKING_01");
        int places = config.integer("parking.places", 100);
        validate(parkingId, places);
        this.lot = new ParkingLot(places);
        this.state = new AgentState(config.decimal("sim.target", 0.6));
        this.commands = new AgentCommands(state, link, outbox);
        fillInitialOccupancy();
    }

    /** Le serveur rejette un REGISTER invalide : on échoue tout de suite avec un message clair plutôt qu'en boucle de reconnexion. */
    private static void validate(String id, int places) {
        if (!id.matches(ID_PATTERN)) throw new IllegalArgumentException("parking.id invalide : " + id);
        if (places < 1 || places > MAX_PLACES) throw new IllegalArgumentException("parking.places doit être entre 1 et " + MAX_PLACES);
    }

    private void fillInitialOccupancy() {
        int initial = (int) (lot.total() * state.getTarget());
        for (int i = 0; i < initial; i++) lot.occupyRandom();
    }

    public void start() {
        spawn("simulation", new SimulationThread(config, lot, state, outbox));
        spawn("udp-sender", new UdpSenderThread(config, parkingId, lot, state));
        spawn("tcp-reader", new TcpReaderThread(config, parkingId, lot, state, outbox, link, commands));
        spawn("tcp-writer", new TcpWriterThread(state, outbox, link));
    }

    /** Arrêt propre : le drapeau volatile arrête les boucles, interrupt() réveille les threads endormis ou en attente. */
    public void stop() {
        state.stop();
        link.close();
        for (Thread t : threads) t.interrupt();
    }

    public void runConsole() {
        new AgentConsole(parkingId, lot, state, commands).run();
        stop();
    }

    private void spawn(String name, Runnable task) {
        Thread t = new Thread(task, name);
        t.setDaemon(true);
        threads.add(t);
        t.start();
    }

    public static void main(String[] args) throws IOException {
        if (args.length != 1) {
            System.out.println("Usage : java -cp out ma.parknet.agent.ParkingAgent config/agents/parking01.properties");
            return;
        }
        ParkingAgent agent;
        try {
            agent = new ParkingAgent(new Config(args[0]));
        } catch (IllegalArgumentException e) {
            Log.info("Configuration invalide : " + e.getMessage());
            return;
        }
        agent.start();
        agent.runConsole();
    }
}
