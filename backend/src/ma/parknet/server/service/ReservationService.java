package ma.parknet.server.service;

import ma.parknet.common.Log;
import ma.parknet.common.Protocol;
import java.util.*;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;
import ma.parknet.server.model.*;

/**
 * Gestion des réservations concurrentes.
 * Protection contre la double réservation en deux étapes :
 *   1. Côté serveur : un ReentrantLock rend atomique « la place est-elle libre ? puis je la prends ».
 *      Si N threads visent la même place au même instant, un seul réussit.
 *   2. Côté agent : le gagnant envoie RESERVE en TCP et attend un ACK. L'agent vérifie,
 *      dans une méthode synchronized, que le capteur voit toujours la place libre.
 * Sous le même verrou : un véhicule n'a qu'une réservation en cours, tous parkings confondus.
 *
 * Le verrou ne protège que la mémoire : aucun envoi réseau n'est fait en le tenant (règle 3 du README, partie 6).
 * Toute opération qui attend l'agent suit trois temps : marquer sous verrou, envoyer hors verrou,
 * valider sous verrou.
 * Appelée par les threads RMI, REST et watchdog.
 */
public class ReservationService {

    // Un seul verrou pour les quatre collections ci-dessous
    private final Lock lock = new ReentrantLock();

    // Clé "parkingId#place" → réservation qui occupe la place
    private final Map<String, Reservation> byPlace = new HashMap<>();

    // id → réservation
    private final Map<String, Reservation> all = new HashMap<>();

    // Réservation terminée → instant de fin (ms), pour la purge
    private final Map<Reservation, Long> endedAt = new HashMap<>();

    // Réservations dont un ordre (CHECK_IN ou FREE) attend l'ACK de l'agent.
    // Tant qu'une réservation y figure, aucune autre opération ne peut la modifier.
    private final Set<Reservation> pending = new HashSet<>();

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

    /** « 12345-a-6 », « 12345 A 6 » et « 12345A6 » désignent le même véhicule. */
    private static String vehicleOf(String plate) {
        return plate.toUpperCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", "");
    }

    /** La place n'est donnée qu'à l'auteur de la réservation : une plaque ne doit pas permettre de localiser autrui. */
    private ServiceException vehicleBusy(Reservation other, String username) throws ServiceException {
        String where = other.username.equals(username)
                ? " (place " + other.place + ", " + parkings.findParkingById(other.parkingId).getName() + ")" : "";
        return new ServiceException(409, "Ce véhicule a déjà une réservation en cours" + where);
    }

    public Reservation reserve(String parkingId, int place, String username, String plate) throws ServiceException {
        Parking p = parkings.findParkingById(parkingId);
        if (!p.isOnline()) throw new ServiceException(503, "Ce parking est momentanément indisponible");
        if (place < 1 || place > p.getTotal()) throw new ServiceException(400, "Numéro de place invalide");
        plate = plate == null ? "" : plate.trim();
        int plateMax = settings.get(SettingsService.PLATE_MAX);
        String vehicle = vehicleOf(plate);
        if (vehicle.isEmpty() || plate.length() > plateMax)
            throw new ServiceException(400, "Immatriculation requise (" + plateMax + " caractères max)");

        // Le délai d'expiration en vigueur au moment de la réservation fixe son échéance :
        // un changement ultérieur du réglage ne s'applique qu'aux nouvelles réservations.
        long now = System.currentTimeMillis();
        long ttlMs = settings.get(SettingsService.RESERVATION_EXPIRE_MINUTES) * 60_000L;
        Reservation r = new Reservation(UUID.randomUUID().toString().substring(0, 8).toUpperCase(),
                parkingId, place, username, plate, now, now + ttlMs);
        String k = key(parkingId, place);

        // Verrouillage atomique côté serveur : un seul thread peut réserver la même place,
        // et un seul peut réserver pour le même véhicule
        Reservation sameVehicle = null;
        lock.lock();
        try {
            if (byPlace.containsKey(k)) throw new ServiceException(409, "Cette place est déjà réservée");
            for (Reservation other : byPlace.values())
                if (vehicleOf(other.plate).equals(vehicle)) sameVehicle = other;
            if (sameVehicle == null) byPlace.put(k, r);
        } finally {
            lock.unlock();
        }
        if (sameVehicle != null) throw vehicleBusy(sameVehicle, username);

        boolean confirmed = false;
        try {
            // Confirmation côté agent (hors verrou) : vérifie que la place est physiquement libre
            agents.sendPlaceOrder(parkingId, Protocol.ACTION_RESERVE, place);
            confirmed = true;
        } finally {
            lock.lock();
            try {
                if (confirmed) {
                    r.setStatus(ReservationStatus.ACTIVE);
                    all.put(r.id, r);
                } else {
                    byPlace.remove(k, r);   // refus ou panne : la place redevient réservable
                }
            } finally {
                lock.unlock();
            }
        }
        addHistory(HistoryType.RESERVATION, r, username, "Réservation " + r.id + " de la place " + place);
        return r;
    }

    public Reservation cancel(String id, String username, boolean admin) throws ServiceException {
        Reservation r = find(id, username, admin);
        begin(r, ReservationStatus.ACTIVE, "Seule une réservation active peut être annulée");
        freePlace(r, ReservationStatus.ANNULEE);
        addHistory(HistoryType.ANNULATION, r, username, "Annulation de la réservation " + r.id + " (place " + r.place + ")");
        return r;
    }

    public Reservation checkIn(String id, String username, boolean admin) throws ServiceException {
        Reservation r = find(id, username, admin);
        // 1. Sous verrou : vérifier le statut et marquer l'opération en cours
        begin(r, ReservationStatus.ACTIVE, "Cette réservation n'est plus active");
        boolean confirmed = false;
        try {
            // 2. Appel réseau HORS du verrou
            agents.sendPlaceOrder(r.parkingId, Protocol.ACTION_CHECK_IN, r.place);
            confirmed = true;
        } finally {
            // 3. Sous verrou : valider l'arrivée et retirer la marque
            lock.lock();
            try {
                if (confirmed) r.setStatus(ReservationStatus.UTILISEE);
                pending.remove(r);
            } finally {
                lock.unlock();
            }
        }
        addHistory(HistoryType.ARRIVEE, r, username, "Arrivée sur la place réservée " + r.place + " (" + r.id + ")");
        return r;
    }

    public Reservation release(String id, String username, boolean admin) throws ServiceException {
        Reservation r = find(id, username, admin);
        begin(r, ReservationStatus.UTILISEE, "La place doit être occupée pour être libérée");
        freePlace(r, ReservationStatus.LIBEREE);
        addHistory(HistoryType.LIBERATION, r, username, "Libération de la place " + r.place + " (" + r.id + ")");
        return r;
    }

    /**
     * Appelée quand un compte est supprimé : ses réservations actives sont annulées, les places sont rendues.
     * Une voiture déjà garée (UTILISEE) garde sa place : un administrateur la libère à son départ.
     */
    public void cancelAllOf(String username) {
        for (Reservation r : listReservations(username, false)) {
            if (r.getStatus() != ReservationStatus.ACTIVE) continue;
            try {
                cancel(r.id, username, false);
            } catch (ServiceException e) {
                // Une autre opération vient de la changer, sinon elle expirera
                Log.info("Réservation " + r.id + " non annulée : " + e.getMessage());
            }
        }
    }

    /** Appelée par le watchdog : libère les réservations non honorées à temps. */
    public void expireOld() {
        List<Reservation> snapshot;
        lock.lock();
        try {
            snapshot = new ArrayList<>(all.values());
        } finally {
            lock.unlock();
        }
        long now = System.currentTimeMillis();
        for (Reservation r : snapshot) {
            lock.lock();
            try {
                if (r.getStatus() != ReservationStatus.ACTIVE || r.expiresAt > now) continue;
                if (!pending.add(r)) continue;   // opération en cours : on revérifiera au prochain tour
            } finally {
                lock.unlock();
            }
            freePlace(r, ReservationStatus.EXPIREE);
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
        lock.lock();
        try {
            Iterator<Map.Entry<Reservation, Long>> it = endedAt.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<Reservation, Long> e = it.next();
                if (now - e.getValue() > keepMs) {
                    all.remove(e.getKey().id);
                    it.remove();
                }
            }
        } finally {
            lock.unlock();
        }
    }

    /** Vérifie le statut attendu et marque la réservation « opération en cours », de façon atomique. */
    private void begin(Reservation r, ReservationStatus expected, String wrongStatus) throws ServiceException {
        lock.lock();
        try {
            if (r.getStatus() != expected) throw new ServiceException(409, wrongStatus);
            if (!pending.add(r))
                throw new ServiceException(409, "Une opération est déjà en cours sur cette réservation");
        } finally {
            lock.unlock();
        }
    }

    /** Envoie FREE à l'agent sans verrou, puis termine la réservation sous verrou. r doit être dans pending. */
    private void freePlace(Reservation r, ReservationStatus finalStatus) {
        boolean sent = false;
        try {
            // L'ordre FREE part avant de rendre la clé : un nouveau RESERVE passera forcément après.
            try {
                agents.sendPlaceOrder(r.parkingId, Protocol.ACTION_FREE, r.place);
            } catch (ServiceException ignored) {
                // Agent hors ligne : il se resynchronisera à sa reconnexion.
            }
            sent = true;
        } finally {
            lock.lock();
            try {
                if (sent) {
                    r.setStatus(finalStatus);
                    byPlace.remove(key(r.parkingId, r.place), r);
                    endedAt.put(r, System.currentTimeMillis());   // départ du délai de purge
                }
                pending.remove(r);
            } finally {
                lock.unlock();
            }
        }
    }

    private Reservation find(String id, String username, boolean admin) throws ServiceException {
        Reservation r;
        lock.lock();
        try {
            r = id == null ? null : all.get(id);
        } finally {
            lock.unlock();
        }
        if (r == null || (!admin && !r.username.equals(username)))
            throw new ServiceException(404, "Réservation introuvable");
        return r;
    }

    private void addHistory(HistoryType type, Reservation r, String by, String message) {
        history.addEntry(type, r.parkingId, by, message);
    }

    /** Réservations actives bloquant une place : utilisées pour la resynchronisation des agents. */
    public List<Reservation> activeFor(String parkingId) {
        List<Reservation> out = new ArrayList<>();
        lock.lock();
        try {
            for (Reservation r : byPlace.values())
                if (r.parkingId.equals(parkingId)) out.add(r);
        } finally {
            lock.unlock();
        }
        return out;
    }

    public List<Reservation> listReservations(String username, boolean admin) {
        List<Reservation> out = new ArrayList<>();
        lock.lock();
        try {
            for (Reservation r : all.values())
                if (admin || r.username.equals(username)) out.add(r);
        } finally {
            lock.unlock();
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
