package ma.parknet.server.service;

import ma.parknet.common.Protocol;
import java.util.*;
import ma.parknet.server.model.*;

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

    // Réservation terminée → instant de fin (ms), pour la purge — protégée par synchronized(all)
    private final Map<Reservation, Long> endedAt = new HashMap<>();

    // Réservations dont le check-in attend l'ACK de l'agent — protégé par synchronized(checkingIn).
    // N'est lu et modifié que sous synchronized(r) : ordre des verrous toujours r puis checkingIn.
    private final Set<Reservation> checkingIn = new HashSet<>();

    private final ParkingService parkings;
    private final AgentGateway agents;
    private final HistoryService history;
    private final NotificationService notifications;
    private final SettingsService settings;   // expiration, purge, longueur de plaque : lus à chaque usage

    public ReservationService(ParkingService parkings, AgentGateway agents, HistoryService history,
                              NotificationService notifications, SettingsService settings) {
        this.parkings = parkings;
        this.agents = agents;
        this.history = history;
        this.notifications = notifications;
        this.settings = settings;
    }

    private static String key(String parkingId, int place) { return parkingId + "#" + place; }

    public Reservation reserve(String parkingId, int place, String username, String plate) throws ServiceException {
        Parking p = parkings.findParkingById(parkingId);
        if (!p.isOnline()) throw new ServiceException(503, "Ce parking est momentanément indisponible");
        if (place < 1 || place > p.getTotal()) throw new ServiceException(400, "Numéro de place invalide");
        plate = plate == null ? "" : plate.trim();
        int plateMax = settings.get(SettingsService.PLATE_MAX);
        if (plate.isEmpty() || plate.length() > plateMax)
            throw new ServiceException(400, "Immatriculation requise (" + plateMax + " caractères max)");

        // Le délai d'expiration en vigueur au moment de la réservation fixe son échéance :
        // un changement ultérieur du réglage ne s'applique qu'aux nouvelles réservations.
        long now = System.currentTimeMillis();
        long ttlMs = settings.get(SettingsService.RESERVATION_EXPIRE_MINUTES) * 60_000L;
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

        r.setStatus(ReservationStatus.ACTIVE);
        synchronized (all) { all.put(r.id, r); }
        addHistory(HistoryType.RESERVATION, r, username, "Réservation " + r.id + " de la place " + place);
        return r;
    }

    public Reservation cancel(String id, String username, boolean admin) throws ServiceException {
        Reservation r = find(id, username, admin);
        synchronized (r) {
            if (r.getStatus() != ReservationStatus.ACTIVE)
                throw new ServiceException(409, "Seule une réservation active peut être annulée");
            if (isCheckingIn(r))
                throw new ServiceException(409, "L'arrivée sur cette place est en cours d'enregistrement");
            end(r, ReservationStatus.ANNULEE);
        }
        addHistory(HistoryType.ANNULATION, r, username, "Annulation de la réservation " + r.id + " (place " + r.place + ")");
        return r;
    }

    public Reservation checkIn(String id, String username, boolean admin) throws ServiceException {
        Reservation r = find(id, username, admin);
        // 1. Sous verrou : vérifier le statut et marquer le check-in en cours.
        //    Tant que la marque est posée, cancel() refuse et expireOld() attend :
        //    personne ne peut libérer la place pendant que l'agent traite CHECK_IN.
        synchronized (r) {
            if (r.getStatus() != ReservationStatus.ACTIVE)
                throw new ServiceException(409, "Cette réservation n'est plus active");
            if (isCheckingIn(r))
                throw new ServiceException(409, "L'arrivée sur cette place est déjà en cours d'enregistrement");
            synchronized (checkingIn) { checkingIn.add(r); }
        }
        // 2. Appel réseau HORS du verrou — règle README §6.3
        try {
            agents.sendPlaceOrder(r.parkingId, Protocol.ACTION_CHECK_IN, r.place);
        } catch (ServiceException e) {
            synchronized (r) {
                synchronized (checkingIn) { checkingIn.remove(r); }
            }
            throw e;
        }
        // 3. Sous verrou : valider l'arrivée et retirer la marque
        synchronized (r) {
            r.setStatus(ReservationStatus.UTILISEE);
            synchronized (checkingIn) { checkingIn.remove(r); }
        }
        addHistory(HistoryType.ARRIVEE, r, username, "Arrivée sur la place réservée " + r.place + " (" + r.id + ")");
        return r;
    }

    public Reservation release(String id, String username, boolean admin) throws ServiceException {
        Reservation r = find(id, username, admin);
        synchronized (r) {
            if (r.getStatus() != ReservationStatus.UTILISEE)
                throw new ServiceException(409, "La place doit être occupée pour être libérée");
            end(r, ReservationStatus.LIBEREE);
        }
        addHistory(HistoryType.LIBERATION, r, username, "Libération de la place " + r.place + " (" + r.id + ")");
        return r;
    }

    /** Appelée par le watchdog : libère les réservations non honorées à temps. */
    public void expireOld() {
        List<Reservation> snapshot;
        synchronized (all) { snapshot = new ArrayList<>(all.values()); }
        long now = System.currentTimeMillis();
        for (Reservation r : snapshot) {
            synchronized (r) {
                if (r.getStatus() != ReservationStatus.ACTIVE || r.expiresAt > now) continue;
                if (isCheckingIn(r)) continue;   // arrivée en cours : on revérifiera au prochain tour
                end(r, ReservationStatus.EXPIREE);
            }
            addHistory(HistoryType.EXPIRATION, r, r.username, "Réservation " + r.id + " expirée (place " + r.place + ")");
        }
        purgeEnded(now);
    }

    /**
     * Retire de la liste les réservations terminées depuis plus de reservation.keep.hours.
     * Elles restent dans l'historique. Appelée par le watchdog à chaque tour.
     */
    private void purgeEnded(long now) {
        long keepMs = settings.get(SettingsService.RESERVATION_KEEP_HOURS) * 3_600_000L;
        synchronized (all) {
            Iterator<Map.Entry<Reservation, Long>> it = endedAt.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<Reservation, Long> e = it.next();
                if (now - e.getValue() > keepMs) {
                    all.remove(e.getKey().id);
                    it.remove();
                }
            }
        }
    }

    private void end(Reservation r, ReservationStatus finalStatus) {
        // L'ordre FREE part avant de rendre la clé : un nouveau RESERVE passera forcément après.
        try {
            agents.sendPlaceOrder(r.parkingId, Protocol.ACTION_FREE, r.place);
        } catch (ServiceException ignored) {
            // Agent hors ligne : il se resynchronisera à sa reconnexion.
        }
        r.setStatus(finalStatus);
        synchronized (locks) { locks.remove(key(r.parkingId, r.place), r); }
        synchronized (all) { endedAt.put(r, System.currentTimeMillis()); }   // départ du délai de purge
    }

    private boolean isCheckingIn(Reservation r) {
        synchronized (checkingIn) { return checkingIn.contains(r); }
    }

    private Reservation find(String id, String username, boolean admin) throws ServiceException {
        Reservation r;
        synchronized (all) { r = id == null ? null : all.get(id); }
        if (r == null || (!admin && !r.username.equals(username)))
            throw new ServiceException(404, "Réservation introuvable");
        return r;
    }

    private void addHistory(HistoryType type, Reservation r, String by, String message) {
        history.addEntry(type, r.parkingId, by, message);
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
        // Les plus récentes d'abord
        Collections.sort(out, new Comparator<Reservation>() {
            @Override public int compare(Reservation a, Reservation b) {
                return Long.compare(b.createdAt, a.createdAt);
            }
        });
        return out;
    }
}
