package ma.parknet.server.service;

import java.util.*;
import ma.parknet.common.Log;
import ma.parknet.common.Protocol;
import ma.parknet.server.model.*;
import ma.parknet.server.model.Reservation.Status;

/**
 * Registre central des parkings : agrégation de l'état, détection d'inactivité, alertes de seuil.
 * Utilisé par TcpServer (thread tcp-*), UdpServer (thread udp-receiver) et WatchdogThread.
 */
public class ParkingService {

    // HashMap protégée par synchronized(parkings)
    private final Map<String, Parking> parkings = new HashMap<>();
    private final HistoryService history;
    private final NotificationService notifications;
    private final long timeoutMs;
    private volatile int globalThreshold;
    private volatile ReservationService reservations;

    public ParkingService(HistoryService history, NotificationService notifications,
                          int timeoutSeconds, int threshold) {
        this.history = history;
        this.notifications = notifications;
        this.timeoutMs = timeoutSeconds * 1000L;
        this.globalThreshold = threshold;
    }

    /**
     * Démarre le thread watchdog — conforme au cours :
     * implements Runnable + new Thread(...).start() + volatile boolean running + Thread.sleep().
     */
    public void start(ReservationService reservations) {
        this.reservations = reservations;
        Thread watchdog = new Thread(new WatchdogThread(), "watchdog");
        watchdog.setDaemon(true);
        watchdog.start();
    }

    // ---------------------------------------------------------------------------
    // Thread Watchdog — surveillance périodique toutes les secondes
    // ---------------------------------------------------------------------------
    private class WatchdogThread implements Runnable {
        private volatile boolean running = true;

        @Override public void run() {
            Log.info("Watchdog démarré.");
            while (running) {
                try {
                    tick();
                    Thread.sleep(1000);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    running = false;
                } catch (RuntimeException e) {
                    Log.info("Erreur watchdog : " + e.getMessage());
                }
            }
            Log.info("Watchdog arrêté.");
        }
    }

    private void tick() {
        reservations.expireOld();
        List<Parking> snapshot;
        synchronized (parkings) { snapshot = new ArrayList<>(parkings.values()); }
        for (Parking p : snapshot) {
            if (p.markOfflineIfSilent(timeoutMs)) {
                event("AGENT_INACTIF", p.id,
                        "Agent inactif : aucun message depuis plus de " + timeoutMs / 1000 + " s");
            }
            checkThreshold(p);
        }
    }

    private void checkThreshold(Parking p) {
        if (!p.isOnline()) return;
        ParkingInfo i = getParking(p);
        if (!p.isAlerting() && i.occupancyRate() >= i.threshold()) {
            p.setAlerting(true);
            event("ALERTE_SEUIL", p.id,
                    "Taux d'occupation de " + Math.round(i.occupancyRate()) + " % (seuil : " + i.threshold() + " %)");
        } else if (p.isAlerting() && i.occupancyRate() < i.threshold() - 3) {
            p.setAlerting(false);
            event("ALERTE_SEUIL_LEVEE", p.id,
                    "Le taux d'occupation est redescendu à " + Math.round(i.occupancyRate()) + " %");
        }
    }

    private void event(String type, String parkingId, String message) {
        history.addEntry(type, parkingId, "", message);
        notifications.publishAlert(type, parkingId, message);
        notifications.stateChanged();
    }

    public Parking register(String id, String name, String city, String address, int total, String session) {
        Parking p;
        synchronized (parkings) {
            p = parkings.get(id);
            if (p == null) {
                p = new Parking(id);
                parkings.put(id, p);
            }
        }
        p.register(name, city, address, total, session);
        history.addEntry("CONNEXION", id, "", "Agent enregistré : " + name + " (" + total + " places)");
        if (p.markOnline()) event("AGENT_RECONNECTE", id, "Agent connecté : " + name);
        return p;
    }

    public void onState(String id, String session, long seq, String places) {
        Parking p;
        synchronized (parkings) { p = parkings.get(id); }
        if (p == null || !p.update(session, seq, places)) return;
        if (p.markOnline()) event("AGENT_RECONNECTE", id, "L'agent transmet de nouveau");
        notifications.stateChanged();
    }

    public void onAgentEvent(String id, String type, String message) {
        if (Protocol.EVENT_ENTRY.equals(type) || Protocol.EVENT_EXIT.equals(type)) {
            history.addEntry(Protocol.EVENT_ENTRY.equals(type) ? "ENTREE" : "SORTIE", id, "", message);
        } else if (Protocol.EVENT_FULL.equals(type) || Protocol.EVENT_SPACE_AVAILABLE.equals(type)
                || Protocol.EVENT_ANOMALY.equals(type)) {
            String mapped = Protocol.EVENT_FULL.equals(type) ? "COMPLET"
                    : Protocol.EVENT_ANOMALY.equals(type) ? "ANOMALIE" : "ALERTE_SEUIL_LEVEE";
            event(mapped, id, message);
        } else {
            history.addEntry("CONNEXION", id, "", type + " : " + message);
        }
    }

    /** Retrouve le Parking interne par son identifiant. Lève ServiceException 404 si inconnu. */
    public Parking findParkingById(String id) throws ServiceException {
        Parking p;
        synchronized (parkings) { p = id == null ? null : parkings.get(id); }
        if (p == null) throw new ServiceException(404, "Parking introuvable");
        return p;
    }

    /**
     * Retourne la vue consolidée d'un parking à partir de son objet interne.
     * Les places vues par UDP sont corrigées par les réservations du serveur (qui font foi).
     */
    public ParkingInfo getParking(Parking p) {
        char[] places;
        synchronized (p) { places = p.getPlaces().toCharArray(); }
        for (int i = 0; i < places.length; i++) {
            if (places[i] == Protocol.STATE_RESERVED || places[i] == Protocol.STATE_IN_USE)
                places[i] = Protocol.STATE_FREE;
        }
        for (Reservation r : reservations.activeFor(p.id)) {
            if (r.place <= places.length)
                places[r.place - 1] = r.getStatus() == Status.IN_USE
                        ? Protocol.STATE_IN_USE : Protocol.STATE_RESERVED;
        }
        int free = 0, reserved = 0;
        for (char c : places) {
            if (c == Protocol.STATE_FREE) free++;
            else if (c == Protocol.STATE_RESERVED) reserved++;
        }
        int total = places.length;
        double rate = total == 0 ? 0 : Math.round((total - free) * 1000.0 / total) / 10.0;
        Integer t = p.getThreshold();
        return new ParkingInfo(p.id, p.getName(), p.getCity(), p.getAddress(), total, free,
                total - free - reserved, reserved, rate, p.isOnline(),
                t != null ? t : globalThreshold, p.isAlerting(), p.getLastSeen(), new String(places));
    }

    /** Retourne la vue consolidée d'un parking par son identifiant. */
    public ParkingInfo getParking(String parkingId) throws ServiceException {
        return getParking(findParkingById(parkingId));
    }

    /** Retourne la liste de tous les parkings triés par identifiant. */
    public List<ParkingInfo> listParkings() {
        List<Parking> snapshot;
        synchronized (parkings) { snapshot = new ArrayList<>(parkings.values()); }
        List<ParkingInfo> out = new ArrayList<>();
        for (Parking p : snapshot) out.add(getParking(p));
        out.sort(Comparator.comparing(ParkingInfo::id));
        return out;
    }

    /**
     * Recherche de parkings par texte libre, ville et/ou disponibilité.
     * query et city vides = pas de filtre sur ce champ.
     */
    public List<ParkingInfo> searchParkings(String query, String city, boolean onlyAvailable) {
        List<ParkingInfo> out = new ArrayList<>();
        for (ParkingInfo p : listParkings()) {
            if (query != null && !query.isEmpty()) {
                String q = query.toLowerCase();
                boolean match = p.id().toLowerCase().contains(q)
                        || p.name().toLowerCase().contains(q)
                        || p.city().toLowerCase().contains(q);
                if (!match) continue;
            }
            if (city != null && !city.isEmpty()
                    && !p.city().toLowerCase().contains(city.toLowerCase())) continue;
            if (onlyAvailable && p.available() <= 0) continue;
            out.add(p);
        }
        return out;
    }

    /** Taux d'occupation global (toutes places de tous les parkings en ligne). */
    public double getGlobalOccupancyRate() {
        int totalPlaces = 0, totalFree = 0;
        for (ParkingInfo p : listParkings()) {
            if (!p.online()) continue;
            totalPlaces += p.total();
            totalFree += p.available();
        }
        return totalPlaces == 0 ? 0 : Math.round((totalPlaces - totalFree) * 1000.0 / totalPlaces) / 10.0;
    }

    public void setGlobalThreshold(int value, String adminUsername) throws ServiceException {
        if (value < 1 || value > 100)
            throw new ServiceException(400, "Le seuil doit être compris entre 1 et 100");
        globalThreshold = value;
        history.addEntry("ALERTE_SEUIL", "", adminUsername, "Seuil global fixé à " + value + " %");
        notifications.stateChanged();
    }

    public int getGlobalThreshold() { return globalThreshold; }
}
