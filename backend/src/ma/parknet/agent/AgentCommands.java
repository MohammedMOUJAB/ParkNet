package ma.parknet.agent;

import ma.parknet.common.Config;
import ma.parknet.common.Log;
import ma.parknet.common.Protocol;

/**
 * Commandes de pilotage de l'agent. Deux sources les appellent : le serveur (message TCP CONTROL, thread tcp-reader)
 * et la console locale (thread main). Les deux passent par ici pour que le comportement soit identique.
 */
public class AgentCommands {
    private static final int DEFAULT_OUTAGE_SECONDS = 30;
    private static final int MAX_OUTAGE_SECONDS = 3600;

    private final AgentState state;
    private final TcpLink link;
    private final EventOutbox outbox;

    public AgentCommands(AgentState state, TcpLink link, EventOutbox outbox) {
        this.state = state;
        this.link = link;
        this.outbox = outbox;
    }

    /** @return false si l'action est inconnue */
    public boolean execute(String action, int seconds) {
        if (action == null) return false;
        switch (action) {
            case Protocol.CONTROL_OUTAGE -> startOutage(seconds);
            case Protocol.CONTROL_ANOMALY -> outbox.publish(Protocol.EVENT_ANOMALY, "Anomalie déclenchée manuellement (barrière bloquée)");
            case Protocol.CONTROL_FILL -> {
                state.fillTarget();
                Log.info("Simulation : remplissage du parking");
            }
            case Protocol.CONTROL_EMPTY -> {
                state.emptyTarget();
                Log.info("Simulation : vidage du parking");
            }
            case Protocol.CONTROL_AUTO -> {
                state.resetTarget();
                Log.info("Simulation : mode normal");
            }
            default -> {
                Log.info("Commande inconnue : " + action);
                return false;
            }
        }
        return true;
    }

    /**
     * Panne simulée : on coupe la connexion TCP et on arrête l'UDP. Le serveur ne reçoit plus rien,
     * son watchdog déclare l'agent inactif, puis l'agent se reconnecte seul à la fin de la panne.
     */
    private void startOutage(int seconds) {
        int duration = seconds < 1 ? DEFAULT_OUTAGE_SECONDS : Math.min(seconds, MAX_OUTAGE_SECONDS);
        state.startOutage(duration);
        Log.info("*** Panne de communication simulée pendant " + duration + " s ***");
        link.close();
    }
}
