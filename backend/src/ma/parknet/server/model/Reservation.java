package ma.parknet.server.model;

import java.io.Serializable;

/** Une réservation. Les transitions d'état sont faites sous le verrou de l'objet (voir ReservationService). */
public class Reservation implements Serializable {
    private static final long serialVersionUID = 1L;

    public final String id, parkingId, username, plate;
    public final int place;
    public final long createdAt, expiresAt;
    private volatile ReservationStatus status = ReservationStatus.EN_ATTENTE;

    public Reservation(String id, String parkingId, int place, String username, String plate, long createdAt, long expiresAt) {
        this.id = id;
        this.parkingId = parkingId;
        this.place = place;
        this.username = username;
        this.plate = plate;
        this.createdAt = createdAt;
        this.expiresAt = expiresAt;
    }

    public ReservationStatus getStatus() { return status; }
    public void setStatus(ReservationStatus s) { status = s; }

    @Override public String toString() {
        return id + " | " + parkingId + " place " + place + " | " + username + " | " + plate + " | " + status;
    }
}
