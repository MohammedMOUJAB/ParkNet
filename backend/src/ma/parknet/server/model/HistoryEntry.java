package ma.parknet.server.model;

import ma.parknet.common.Json;

import java.io.Serializable;
import java.util.Map;

/** Une ligne de l'historique (événement ou opération). */
public record HistoryEntry(long time, String type, String parkingId, String username, String message)
        implements Serializable {
    public Map<String, Object> toMap() {
        return Json.obj("time", time, "type", type, "parkingId", parkingId, "username", username, "message", message);
    }
}
