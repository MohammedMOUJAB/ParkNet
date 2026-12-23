package ma.parknet.agent;

import java.util.Random;
import ma.parknet.common.Config;
import ma.parknet.common.Protocol;

/**
 * Thread « simulation » : simule les capteurs (entrées et sorties de véhicules, anomalies).
 * Écrit dans ParkingLot (synchronized) et dépose les événements dans EventOutbox.
 * Le taux d'occupation visé vient de AgentState.getTarget() : la console et le serveur peuvent le modifier en cours de route.
 */
public class SimulationThread implements Runnable {
    private static final double ENTRY_PROBABILITY_MIN = 0.05;
    private static final double ENTRY_PROBABILITY_MAX = 0.95;
    private static final double GAP_FOR_BURST = 0.15;
    /** À partir de cette cible, on veut un parking complet (commande FILL). */
    private static final double FULL_TARGET = 1.0;
    private static final int BURST_DIVISOR = 15;

    private final ParkingLot lot;
    private final AgentState state;
    private final EventOutbox outbox;
    private final int intervalMs;
    private final double anomalyProbability;
    private final Random random = new Random();

    public SimulationThread(Config config, ParkingLot lot, AgentState state, EventOutbox outbox) {
        this.lot = lot;
        this.state = state;
        this.outbox = outbox;
        this.intervalMs = Math.max(2, config.integer("sim.interval.ms", 1500));
        this.anomalyProbability = config.decimal("sim.anomaly.probability", 0.003);
    }

    @Override
    public void run() {
        while (state.isRunning()) {
            if (!state.pause(intervalMs / 2 + random.nextInt(intervalMs))) return;
            simulateMovements();
            if (random.nextDouble() < anomalyProbability) {
                int place = 1 + random.nextInt(lot.total());
                outbox.publish(Protocol.EVENT_ANOMALY, "Capteur défaillant détecté sur la place " + place);
            }
        }
    }

    /**
     * Plus l'occupation s'écarte de la cible, plus l'entrée (ou la sortie) est probable et plus les mouvements sont nombreux.
     * Cible « complet » : aucune sortie, sinon le parking se libère puis se remplit sans cesse et l'alerte se répète.
     */
    private void simulateMovements() {
        double occupancy = 1 - lot.count(Protocol.STATE_FREE) / (double) lot.total();
        double target = state.getTarget();
        double gap = target - occupancy;
        double entryProbability = target >= FULL_TARGET ? 1.0
                : Math.max(ENTRY_PROBABILITY_MIN, Math.min(ENTRY_PROBABILITY_MAX, 0.5 + gap * 3));
        int moves = Math.abs(gap) > GAP_FOR_BURST ? Math.max(2, lot.total() / BURST_DIVISOR) : 1;
        for (int m = 0; m < moves; m++) {
            if (random.nextDouble() < entryProbability) {
                int place = lot.occupyRandom();
                if (place > 0) outbox.publish(Protocol.EVENT_ENTRY, "Entrée d'un véhicule, place " + place);
            } else {
                int place = lot.freeRandom();
                if (place > 0) outbox.publish(Protocol.EVENT_EXIT, "Sortie d'un véhicule, place " + place);
            }
            outbox.reportFullTransition(lot);
        }
    }
}
