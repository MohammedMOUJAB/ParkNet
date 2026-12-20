package ma.parknet.server.service;

import ma.parknet.common.Protocol;
import java.util.*;
import ma.parknet.server.model.*;
import ma.parknet.server.model.Reservation.Status;

/**
 * Gestion des réservations concurrentes.
 * Protection contre la double réservation en deux étapes :
 *   1. Côté serveur : synchronized sur locks pour vérifier et verrouiller la place atomiquement.
 *      Si N threads visent la même place au même instant, un seul obtient le verrou.
 *   2. Côté agent : le gagnant envoie RESERVE en TCP et attend un ACK. L'agent vérifie,
 *      dans une méthode synchronized, que le capteur voit toujours la place libre.
 * Appelée par les threads RMI, REST et watchdog.
 */
public class ReservationService {

    // Clé "parkingId#place" → réservation en cours — protégée par synchronized(locks)
    private final Map<String, Reservation> locks = new HashMap<>();

    // id → réservation — protégée par synchronized(all)
    private final Map<String, Reservation> all = new HashMap<>();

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
        if (plate.isEmpty() || plate.length() > 30)
            throw new ServiceException(400, "Immatriculation requise (30 caractères max)");

        long now = System.currentTimeMillis();
        Reservation r = new Reservation(UUID.randomUUID().toString().substring(0, 8).toUpperCase(),
                parkingId, place, username, plate, now, now + ttlMs);
        String k = key(parkingId, place);

        // Verrouillage atomique côté serveur — un seul thread peut réserver la même place
        synchronized (locks) {
            if (locks.containsKey(k)) throw new ServiceException(409, "Cette place est déjà réservée");
            locks.put(k, r);
        }

        try {
            // Confirmation côté agent — vérifie que la place est physiquement libre
            agents.sendPlaceOrder(parkingId, Protocol.ACTION_RESERVE, place);
        } catch (ServiceException e) {
            synchronized (locks) { locks.remove(k, r); }
            throw e;
        }

        r.setStatus(Status.ACTIVE);
        synchronized (all) { all.put(r.id, r); }
        record("RESERVATION", r, username, "Réservation " + r.id + " de la place " + place);
        return r;
    }

    public Reservation cancel(String id, String username, boolean admin) throws ServiceException {
        Reservation r = find(id, username, admin);
        synchronized (r) {
            if (r.getStatus() != Status.ACTIVE)
                throw new ServiceException(409, "Seule une réservation active peut être annulée");
            end(r, Status.CANCELLED);
        }
        record("ANNULATION", r, username, "Annulation de la réservation " + r.id + " (place " + r.place + ")");
        return r;
    }

    public Reservation checkIn(String id, String username, boolean admin) throws ServiceException {
        Reservation r = find(id, username, admin);
        // Vérification du statut sous verrou
        synchronized (r) {
            if (r.getStatus() != Status.ACTIVE)
                throw new ServiceException(409, "Cette réservation n'est plus active");
        }
        // Appel réseau HORS du verrou — règle README §6.3
        agents.sendPlaceOrder(r.parkingId, Protocol.ACTION_CHECK_IN, r.place);
        // Mise à jour du statut sous verrou
        synchronized (r) {
            r.setStatus(Status.IN_USE);
        }
        record("RESERVATION", r, username, "Arrivée sur la place réservée " + r.place + " (" + r.id + ")");
        return r;
    }

    public Reservation release(String id, String username, boolean admin) throws ServiceException {
        Reservation r = find(id, username, admin);
        synchronized (r) {
            if (r.getStatus() != Status.IN_USE)
                throw new ServiceException(409, "La place doit être occupée pour être libérée");
            end(r, Status.COMPLETED);
        }
        record("LIBERATION", r, username, "Libération de la place " + r.place + " (" + r.id + ")");
        return r;
    }

    /** Appelée par le watchdog : libère les réservations non honorées à temps. */
    public void expireOld() {
        List<Reservation> snapshot;
        synchronized (all) { snapshot = new ArrayList<>(all.values()); }
        long now = System.currentTimeMillis();
        for (Reservation r : snapshot) {
            synchronized (r) {
                if (r.getStatus() != Status.ACTIVE || r.expiresAt > now) continue;
                end(r, Status.EXPIRED);
            }
            record("LIBERATION", r, r.username, "Réservation " + r.id + " expirée (place " + r.place + ")");
        }
    }

    private void end(Reservation r, Status finalStatus) {
        // L'ordre FREE part avant de rendre la clé : un nouveau RESERVE passera forcément après.
        try {
            agents.sendPlaceOrder(r.parkingId, Protocol.ACTION_FREE, r.place);
        } catch (ServiceException ignored) {
            // Agent hors ligne : il se resynchronisera à sa reconnexion.
        }
        r.setStatus(finalStatus);
        synchronized (locks) { locks.remove(key(r.parkingId, r.place), r); }
    }

    private Reservation find(String id, String username, boolean admin) throws ServiceException {
        Reservation r;
        synchronized (all) { r = id == null ? null : all.get(id); }
        if (r == null || (!admin && !r.username.equals(username)))
            throw new ServiceException(404, "Réservation introuvable");
        return r;
    }

    private void record(String type, Reservation r, String by, String message) {
        history.addEntry(type, r.parkingId, by, message);
        notifications.stateChanged();
    }

    /** Réservations actives bloquant une place — utilisées pour la resynchronisation des agents. */
    public List<Reservation> activeFor(String parkingId) {
        List<Reservation> out = new ArrayList<>();
        synchronized (locks) {
            for (Reservation r : locks.values())
                if (r.parkingId.equals(parkingId)) out.add(r);
        }
        return out;
    }

    public List<Reservation> listReservations(String username, boolean admin) {
        List<Reservation> out = new ArrayList<>();
        synchronized (all) {
            for (Reservation r : all.values())
                if (admin || r.username.equals(username)) out.add(r);
        }
        out.sort((a, b) -> Long.compare(b.createdAt, a.createdAt));
        return out;
    }
}
