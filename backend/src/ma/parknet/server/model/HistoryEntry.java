package ma.parknet.server.model;

import java.io.Serializable;

/** Une ligne de l'historique (événement ou opération). */
public class HistoryEntry implements Serializable {
    private static final long serialVersionUID = 1L;

    private final long time;
    private final HistoryType type;
    private final String parkingId;
    private final String username;
    private final String message;

    public HistoryEntry(long time, HistoryType type, String parkingId, String username, String message) {
        this.time = time;
        this.type = type;
        this.parkingId = parkingId;
        this.username = username;
        this.message = message;
    }

    public long time() { return time; }
    public HistoryType type() { return type; }
    public String parkingId() { return parkingId; }
    public String username() { return username; }
    public String message() { return message; }
}
