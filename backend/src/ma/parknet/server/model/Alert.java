package ma.parknet.server.model;

import java.io.Serializable;

/**
 * Une alerte. Le champ active (README, partie 3) reste vrai : COMPLET jusqu'à PLACES_DISPONIBLES,
 * ALERTE_SEUIL jusqu'à ALERTE_SEUIL_LEVEE, AGENT_INACTIF jusqu'à AGENT_RECONNECTE.
 * ANOMALIE est ponctuelle : jamais active.
 */
public class Alert implements Serializable {
    private static final long serialVersionUID = 1L;

    private final long time;
    private final HistoryType type;
    private final String parkingId;
    private final String message;
    private final boolean active;

    public Alert(long time, HistoryType type, String parkingId, String message, boolean active) {
        this.time = time;
        this.type = type;
        this.parkingId = parkingId;
        this.message = message;
        this.active = active;
    }

    public long time() { return time; }
    public HistoryType type() { return type; }
    public String parkingId() { return parkingId; }
    public String message() { return message; }
    public boolean active() { return active; }
}
