package ma.parknet.server.service;

import java.util.*;
import ma.parknet.common.Log;
import ma.parknet.common.Protocol;
import ma.parknet.server.model.*;

/**
 * Registre central des parkings : agrégation de l'état, détection d'inactivité, alertes de seuil.
 * Utilisé par TcpServer (thread tcp-*), UdpServer (thread udp-receiver) et WatchdogThread.
 */
public class ParkingService {

    // HashMap protégée par synchronized(parkings)
    private final Map<String, Parking> parkings = new HashMap<>();
    private final HistoryService history;
    private final NotificationService notifications;
    private final SettingsService settings;   // seuils, délai d'inactivité, période : lus à chaque usage
    private volatile ReservationService reservations;

    public ParkingService(HistoryService history, NotificationService notifications, SettingsService settings) {
        this.history = history;
        this.notifications = notifications;
        this.settings = settings;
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
    // Thread Watchdog — surveillance périodique (période réglable : watchdog.period.ms)
    // ---------------------------------------------------------------------------
    private class WatchdogThread implements Runnable {
        private volatile boolean running = true;

        @Override public void run() {
            Log.info("Watchdog démarré.");
            while (running) {
                try {
                    tick();
                    Thread.sleep(settings.get(SettingsService.WATCHDOG_PERIOD_MS));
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
        int timeoutSeconds = settings.get(SettingsService.AGENT_TIMEOUT_SECONDS);
        for (Parking p : snapshot) {
            synchronized (p) {
                if (p.markOfflineIfSilent(timeoutSeconds * 1000L)) {
                    event(HistoryType.AGENT_INACTIF, p.id,
                            "Agent inactif : aucun message depuis plus de " + timeoutSeconds + " s");
                }
            }
            checkThreshold(p);
        }
    }

    private void checkThreshold(Parking p) {
        if (!p.isOnline()) return;
        ParkingInfo i = getParking(p);
        int margin = settings.get(SettingsService.ALERT_MARGIN);
        if (!p.isAlerting() && i.occupancyRate() >= i.threshold()) {
            p.setAlerting(true);
            event(HistoryType.ALERTE_SEUIL, p.id,
                    "Taux d'occupation de " + Math.round(i.occupancyRate()) + " % (seuil : " + i.threshold() + " %)");
        } else if (p.isAlerting() && i.occupancyRate() < i.threshold() - margin) {
            p.setAlerting(false);
            event(HistoryType.ALERTE_SEUIL_LEVEE, p.id,
                    "Le taux d'occupation est redescendu à " + Math.round(i.occupancyRate()) + " %");
        }
    }

    /**
     * Historique + alerte. Appelée sous synchronized(p) pour les passages en ligne / hors ligne :
     * sinon « inactif » (watchdog) et « reconnecté » (UDP) pourraient être enregistrés dans le désordre
     * et laisser une alerte AGENT_INACTIF active sur un parking en ligne.
     * Ordre des verrous : p, puis HistoryService ou NotificationService (qui ne prennent jamais p).
     */
    private void event(HistoryType type, String parkingId, String message) {
        history.addEntry(type, parkingId, "", message);
        notifications.publishAlert(type, parkingId, message);
    }

    public Parking register(String id, String name, String city, String address, int total, String session) {
        Parking p;
        boolean firstTime = false;
        synchronized (parkings) {
            p = parkings.get(id);
            if (p == null) {
                p = new Parking(id);
                parkings.put(id, p);
                firstTime = true;
            }
        }
        synchronized (p) {
            p.register(name, city, address, total, session);
            history.addEntry(HistoryType.CONNEXION, id, "", "Agent enregistré : " + name + " (" + total + " places)");
            // AGENT_RECONNECTE seulement si l'agent avait déjà été vu : un premier enregistrement n'est pas une reconnexion
            if (p.markOnline() && !firstTime) event(HistoryType.AGENT_RECONNECTE, id, "Agent reconnecté : " + name);
        }
        return p;
    }

    /** true si l'agent de ce parking donne signe de vie (pas déclaré inactif par le watchdog). */
    public boolean isOnline(String id) {
        Parking p;
        synchronized (parkings) { p = parkings.get(id); }
        return p != null && p.isOnline();
    }

    public void onState(String id, String session, long seq, String places) {
        Parking p;
        synchronized (parkings) { p = parkings.get(id); }
        if (p == null) return;
        synchronized (p) {
            if (!p.update(session, seq, places)) return;
            if (p.markOnline()) event(HistoryType.AGENT_RECONNECTE, id, "L'agent transmet de nouveau");
        }
    }

    /**
     * Correspondance événement agent -> type d'historique (README §3) :
     * ENTRY -> ENTREE, EXIT -> SORTIE, FULL -> COMPLET, SPACE_AVAILABLE -> PLACES_DISPONIBLES, ANOMALY -> ANOMALIE.
     */
    public void onAgentEvent(String id, String type, String message) {
        if (Protocol.EVENT_ENTRY.equals(type)) {
            history.addEntry(HistoryType.ENTREE, id, "", message);
        } else if (Protocol.EVENT_EXIT.equals(type)) {
            history.addEntry(HistoryType.SORTIE, id, "", message);
        } else if (Protocol.EVENT_FULL.equals(type)) {
            event(HistoryType.COMPLET, id, message);
        } else if (Protocol.EVENT_SPACE_AVAILABLE.equals(type)) {
            event(HistoryType.PLACES_DISPONIBLES, id, message);
        } else if (Protocol.EVENT_ANOMALY.equals(type)) {
            event(HistoryType.ANOMALIE, id, message);
        } else {
            // Hors contrat : journalisé, jamais rangé dans l'historique (charte B/C §2)
            Log.info("Événement inconnu de " + id + " ignoré : " + type);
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
                places[r.place - 1] = r.getStatus() == ReservationStatus.UTILISEE
                        ? Protocol.STATE_IN_USE : Protocol.STATE_RESERVED;
        }
        int free = 0, reserved = 0;
        for (char c : places) {
            if (c == Protocol.STATE_FREE) free++;
            else if (c == Protocol.STATE_RESERVED) reserved++;
        }
        int total = places.length;
        double rate = total == 0 ? 0 : Math.round((total - free) * 1000.0 / total) / 10.0;
        // Seuil propre au parking s'il en a un, sinon le seuil global
        Integer t = settings.getParkingThreshold(p.id);
        return new ParkingInfo(p.id, p.getName(), p.getCity(), p.getAddress(),
                total, total - free - reserved, free, reserved, rate,
                statusOf(p.isOnline(), free, p.isAlerting()),
                t != null ? t : settings.get(SettingsService.ALERT_THRESHOLD), p.getLastSeen(), new String(places));
    }

    /** Priorité d'affichage (README §3) : INACTIF > COMPLET > ALERTE_SEUIL > EN_LIGNE. */
    private static ParkingStatus statusOf(boolean online, int free, boolean alerting) {
        if (!online) return ParkingStatus.INACTIF;
        if (free == 0) return ParkingStatus.COMPLET;
        if (alerting) return ParkingStatus.ALERTE_SEUIL;
        return ParkingStatus.EN_LIGNE;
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
        Collections.sort(out, new Comparator<ParkingInfo>() {
            @Override public int compare(ParkingInfo a, ParkingInfo b) {
                return a.parkingId().compareTo(b.parkingId());
            }
        });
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
                boolean match = p.parkingId().toLowerCase().contains(q)
                        || p.name().toLowerCase().contains(q)
                        || p.city().toLowerCase().contains(q);
                if (!match) continue;
            }
            if (city != null && !city.isEmpty()
                    && !p.city().toLowerCase().contains(city.toLowerCase())) continue;
            if (onlyAvailable && p.availablePlaces() <= 0) continue;
            out.add(p);
        }
        return out;
    }

    /** Taux d'occupation global (toutes places de tous les parkings en ligne). */
    public double getGlobalOccupancyRate() {
        int totalPlaces = 0, totalFree = 0;
        for (ParkingInfo p : listParkings()) {
            if (p.status() == ParkingStatus.INACTIF) continue;
            totalPlaces += p.totalPlaces();
            totalFree += p.availablePlaces();
        }
        return totalPlaces == 0 ? 0 : Math.round((totalPlaces - totalFree) * 1000.0 / totalPlaces) / 10.0;
    }

    /** Seuil global : contrôle des bornes, sauvegarde et historique (SEUIL_MODIFIE) faits par SettingsService. */
    public void setGlobalThreshold(int value, String adminUsername) throws ServiceException {
        settings.setSetting(SettingsService.ALERT_THRESHOLD, value, adminUsername);
    }

    public int getGlobalThreshold() { return settings.get(SettingsService.ALERT_THRESHOLD); }

    /** Seuil propre à un parking, ou null s'il suit le seuil global. 404 si le parking est inconnu. */
    public Integer getParkingThreshold(String parkingId) throws ServiceException {
        findParkingById(parkingId);
        return settings.getParkingThreshold(parkingId);
    }

    /** Fixe le seuil propre à un parking (1 à 100 %), ou le retire avec null. 404 si le parking est inconnu. */
    public void setParkingThreshold(String parkingId, Integer value, String adminUsername) throws ServiceException {
        findParkingById(parkingId);
        settings.setParkingThreshold(parkingId, value, adminUsername);
    }
}
