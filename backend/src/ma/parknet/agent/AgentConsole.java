package ma.parknet.agent;

import java.util.Scanner;
import ma.parknet.common.Log;
import ma.parknet.common.Protocol;

/**
 * Console de démonstration, exécutée par le thread main.
 * Utilisée surtout pour le scénario 4 (agent inactif) et le scénario 3 (parking complet).
 */
public class AgentConsole {
    private static final int DEFAULT_OUTAGE_SECONDS = 30;
    private static final int IDLE_POLL_MS = 60_000;

    private final String parkingId;
    private final ParkingLot lot;
    private final AgentState state;
    private final AgentCommands commands;

    public AgentConsole(String parkingId, ParkingLot lot, AgentState state, AgentCommands commands) {
        this.parkingId = parkingId;
        this.lot = lot;
        this.state = state;
        this.commands = commands;
    }

    public void run() {
        System.out.println("Commandes : status | panne [secondes] | anomalie | remplir | vider | auto | quitter");
        Scanner scanner = new Scanner(System.in);
        while (state.isRunning() && scanner.hasNextLine()) {
            if (!handle(scanner.nextLine().trim())) return;
        }
        // Lancé sans terminal (scripts, arrière-plan) : le thread main doit rester vivant pour garder l'agent en marche.
        while (state.isRunning()) {
            if (!state.pause(IDLE_POLL_MS)) return;
        }
    }

    /** @return false si l'agent doit s'arrêter */
    private boolean handle(String line) {
        if (line.isEmpty()) return true;
        String[] words = line.split("\\s+");
        switch (words[0].toLowerCase()) {
            case "status" -> printStatus();
            case "panne" -> commands.execute(Protocol.CONTROL_OUTAGE, parseSeconds(words));
            case "anomalie" -> commands.execute(Protocol.CONTROL_ANOMALY, 0);
            case "remplir" -> commands.execute(Protocol.CONTROL_FILL, 0);
            case "vider" -> commands.execute(Protocol.CONTROL_EMPTY, 0);
            case "auto" -> commands.execute(Protocol.CONTROL_AUTO, 0);
            case "quitter" -> {
                state.stop();
                return false;
            }
            default -> System.out.println("Commande inconnue");
        }
        return true;
    }

    private void printStatus() {
        String places = lot.snapshot();
        Log.info(parkingId + " : " + ParkingLot.countIn(places, Protocol.STATE_FREE) + "/" + lot.total()
                + " places libres, " + ParkingLot.countIn(places, Protocol.STATE_RESERVED) + " réservées, serveur "
                + (state.getSession() != null ? "connecté" : "déconnecté")
                + (state.isInOutage() ? " (panne simulée, " + state.outageRemainingMs() / 1000 + " s restantes)" : ""));
    }

    private int parseSeconds(String[] words) {
        if (words.length < 2) return DEFAULT_OUTAGE_SECONDS;
        try {
            return Integer.parseInt(words[1]);
        } catch (NumberFormatException e) {
            System.out.println("Durée invalide, " + DEFAULT_OUTAGE_SECONDS + " s utilisées");
            return DEFAULT_OUTAGE_SECONDS;
        }
    }
}
