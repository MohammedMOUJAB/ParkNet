package ma.parknet.agent;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import ma.parknet.common.Config;
import ma.parknet.common.Log;

/**
 * Point d'entrée de l'agent : lit la configuration, crée l'état partagé et lance les threads.
 *
 * Threads : simulation, udp-sender, tcp-reader, tcp-writer (daemon, réunis dans un ThreadGroup), et main (console).
 * Données partagées : ParkingLot (synchronized), AgentState (volatile), EventOutbox (ReentrantLock + Condition),
 * TcpLink (moniteur, wait/notifyAll).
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
    private final ThreadGroup group;   // les 4 threads de cet agent, manipulés comme une seule unité

    public ParkingAgent(Config config) {
        this.config = config;
        this.parkingId = config.str("parking.id", "PARKING_01");
        int places = config.integer("parking.places", 100);
        validate(parkingId, places);
        this.group = new ThreadGroup("agent-" + parkingId);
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
        // La simulation passe après les threads réseau : la priorité n'est qu'une indication pour l'ordonnanceur
        spawn("simulation", new SimulationThread(config, lot, state, outbox), Thread.NORM_PRIORITY - 1);
        spawn("udp-sender", new UdpSenderThread(config, parkingId, lot, state), Thread.NORM_PRIORITY);
        spawn("tcp-reader", new TcpReaderThread(config, parkingId, lot, state, outbox, link, commands), Thread.NORM_PRIORITY);
        spawn("tcp-writer", new TcpWriterThread(state, outbox, link), Thread.NORM_PRIORITY);
    }

    /**
     * Arrêt propre : le drapeau volatile arrête les boucles, interrupt() réveille les threads endormis
     * ou en attente, puis join() attend qu'ils soient réellement terminés.
     */
    public void stop() {
        state.stop();
        link.close();
        group.interrupt();   // interrompt tous les threads du groupe
        try {
            // 2 s au plus par thread : la sortie de l'agent n'est jamais bloquée
            for (Thread t : threads) t.join(2000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    public void runConsole() {
        new AgentConsole(parkingId, lot, state, commands).run();
        stop();
    }

    private void spawn(String name, Runnable task, int priority) {
        Thread t = new Thread(group, task, name);
        t.setDaemon(true);
        t.setPriority(priority);
        threads.add(t);
        t.start();
    }

    public static void main(String[] args) {
        if (args.length != 1) {
            System.out.println("Usage : java -cp out ma.parknet.agent.ParkingAgent config/agents/parking01.properties");
            return;
        }
        ParkingAgent agent;
        try {
            agent = new ParkingAgent(new Config(args[0]));
        } catch (IOException e) {
            Log.info("Fichier de configuration introuvable ou illisible : " + args[0]);
            return;
        } catch (IllegalArgumentException e) {
            Log.info("Configuration invalide : " + e.getMessage());
            return;
        }
        agent.start();
        agent.runConsole();
    }
}
