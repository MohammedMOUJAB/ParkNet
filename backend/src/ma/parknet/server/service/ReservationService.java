package ma.parknet.server.service;

import java.util.*;
import java.util.concurrent.*;
import ma.parknet.server.model.*;
import ma.parknet.server.model.Reservation.Status;

/**
 * Gestion des réservations.
 *
 * Protection contre la double réservation, en deux étapes :
 *   1. Côté serveur : ConcurrentHashMap.putIfAbsent() sur la clé "parking#place" est atomique.
 *      Si N threads visent la même place au même instant, un seul obtient la place.
 *   2. Côté agent : le gagnant envoie RESERVE en TCP et attend un ACK. L'agent vérifie, dans une
 *      méthode synchronized, que le capteur voit toujours la place libre.
 */
public class ReservationService {
    private final ConcurrentMap<String, Reservation> locks = new ConcurrentHashMap<>();  // place -> réservation en cours
    private final ConcurrentMap<String, Reservation> all = new ConcurrentHashMap<>();    // id -> réservation
    private final ParkingService parkings;
    private final AgentGateway agents;
    private final HistoryService history;
    private final NotificationService notifications;
    private final long ttlMs;

    public ReservationService(ParkingService parkings, AgentGateway agents, HistoryService history,
                              NotificationService notifications, int expireMinutes) {
        this.parkings = parkings;
        this.agents = agents;
        this.history = history;
        this.notifications = notifications;
        this.ttlMs = expireMinutes * 60_000L;
    }

    private static String key(String parkingId, int place) { return parkingId + "#" + place; }

    public Reservation reserve(String parkingId, int place, String username, String plate) throws ServiceException {
        Parking p = parkings.findParkingById(parkingId);
        if (!p.isOnline()) throw new ServiceException(503, "Ce parking est momentanément indisponible");
        if (place < 1 || place > p.getTotal()) throw new ServiceException(400, "Numéro de place invalide");
        plate = plate == null ? "" : plate.trim();
        if (plate.isEmpty() || plate.length() > 30) throw new ServiceException(400, "Immatriculation requise (30 caractères max)");

        long now = System.currentTimeMillis();
        Reservation r = new Reservation(UUID.randomUUID().toString().substring(0, 8).toUpperCase(),
                parkingId, place, username, plate, now, now + ttlMs);
        String k = key(parkingId, place);

        if (locks.putIfAbsent(k, r) != null) throw new ServiceException(409, "Cette place est déjà réservée");
        try {
            agents.sendPlaceOrder(parkingId, "RESERVE", place);
        } catch (ServiceException e) {
            locks.remove(k, r);
            throw e;
        }
        r.setStatus(Status.ACTIVE);
        all.put(r.id, r);
        record("RESERVATION", r, username, "Réservation " + r.id + " de la place " + place);
        return r;
    }

    public Reservation cancel(String id, String username, boolean admin) throws ServiceException {
        Reservation r = find(id, username, admin);
        synchronized (r) {
            if (r.getStatus() != Status.ACTIVE) throw new ServiceException(409, "Seule une réservation active peut être annulée");
            end(r, Status.CANCELLED);
        }
        record("CANCELLATION", r, username, "Annulation de la réservation " + r.id + " (place " + r.place + ")");
        return r;
    }

    public Reservation checkIn(String id, String username, boolean admin) throws ServiceException {
        Reservation r = find(id, username, admin);
        synchronized (r) {
            if (r.getStatus() != Status.ACTIVE) throw new ServiceException(409, "Cette réservation n'est plus active");
            agents.sendPlaceOrder(r.parkingId, "CHECK_IN", r.place);
            r.setStatus(Status.IN_USE);
        }
        record("CHECK_IN", r, username, "Arrivée sur la place réservée " + r.place + " (" + r.id + ")");
        return r;
    }

    public Reservation release(String id, String username, boolean admin) throws ServiceException {
        Reservation r = find(id, username, admin);
        synchronized (r) {
            if (r.getStatus() != Status.IN_USE) throw new ServiceException(409, "La place doit être occupée pour être libérée");
            end(r, Status.COMPLETED);
        }
        record("RELEASE", r, username, "Libération de la place " + r.place + " (" + r.id + ")");
        return r;
    }

    /** Appelée par le watchdog : libère les réservations non honorées à temps. */
    public void expireOld() {
        long now = System.currentTimeMillis();
        for (Reservation r : all.values()) {
            synchronized (r) {
                if (r.getStatus() != Status.ACTIVE || r.expiresAt > now) continue;
                end(r, Status.EXPIRED);
            }
            record("EXPIRATION", r, r.username, "Réservation " + r.id + " expirée (place " + r.place + ")");
        }
    }

    private void end(Reservation r, Status finalStatus) {
        // L'ordre FREE part avant de rendre la clé : un nouveau RESERVE passera forcément après.
        try {
            agents.sendPlaceOrder(r.parkingId, "FREE", r.place);
        } catch (ServiceException ignored) {
            // Agent hors ligne : il se resynchronisera à sa reconnexion.
        }
        r.setStatus(finalStatus);
        locks.remove(key(r.parkingId, r.place), r);
    }

    private Reservation find(String id, String username, boolean admin) throws ServiceException {
        Reservation r = id == null ? null : all.get(id);
        if (r == null || (!admin && !r.username.equals(username))) throw new ServiceException(404, "Réservation introuvable");
        return r;
    }

    private void record(String type, Reservation r, String by, String message) {
        history.addEntry(type, r.parkingId, by, message);
        notifications.stateChanged();
    }

    /** Réservations qui bloquent une place (en attente, actives ou en cours d'utilisation). */
    public List<Reservation> activeFor(String parkingId) {
        List<Reservation> out = new ArrayList<>();
        for (Reservation r : locks.values()) if (r.parkingId.equals(parkingId)) out.add(r);
        return out;
    }

    public List<Reservation> listReservations(String username, boolean admin) {
        List<Reservation> out = new ArrayList<>();
        for (Reservation r : all.values()) if (admin || r.username.equals(username)) out.add(r);
        out.sort((a, b) -> Long.compare(b.createdAt, a.createdAt));
        return out;
    }
}
