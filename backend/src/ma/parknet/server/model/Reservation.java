package ma.parknet.server.model;

import ma.parknet.common.Json;

import java.io.Serializable;
import java.util.Map;

/** Une réservation. Les transitions d'état sont faites sous le verrou de l'objet (voir ReservationService). */
public class Reservation implements Serializable {
    private static final long serialVersionUID = 1L;

    public enum Status { PENDING, ACTIVE, IN_USE, COMPLETED, CANCELLED, EXPIRED }

    public final String id, parkingId, username, plate;
    public final int place;
    public final long createdAt, expiresAt;
    private volatile Status status = Status.PENDING;

    public Reservation(String id, String parkingId, int place, String username, String plate, long createdAt, long expiresAt) {
        this.id = id;
        this.parkingId = parkingId;
        this.place = place;
        this.username = username;
        this.plate = plate;
        this.createdAt = createdAt;
        this.expiresAt = expiresAt;
    }

    public Status getStatus() { return status; }
    public void setStatus(Status s) { status = s; }

    public Map<String, Object> toMap() {
        return Json.obj("id", id, "parkingId", parkingId, "place", place, "username", username,
                "plate", plate, "createdAt", createdAt, "expiresAt", expiresAt, "status", status.name());
    }

    @Override public String toString() {
        return id + " | " + parkingId + " place " + place + " | " + username + " | " + plate + " | " + status;
    }
}
