package ma.parknet.server.service;

import java.util.*;
import ma.parknet.common.Log;
import ma.parknet.server.model.Alert;
import ma.parknet.server.model.HistoryType;

/**
 * Alertes (parking complet, seuil dépassé, agent inactif, anomalie...).
 * Le site web les lit par polling (GET /api/alerts toutes les 2 s) : aucun abonné à prévenir (README, partie 4, écart 8).
 * Appelé par les threads watchdog, tcp-* et udp-receiver ; lu par les threads http-* et RMI.
 */
public class NotificationService {

    // Dernières alertes (au plus alerts.memory.max), la plus récente en tête, protégé par synchronized(this)
    private final List<Alert> recent = new ArrayList<>();

    private final SettingsService settings;   // nombre d'alertes gardées en mémoire (alerts.memory.max)

    public NotificationService(SettingsService settings) {
        this.settings = settings;
    }

    /**
     * Enregistre une alerte. N'appelle aucun code extérieur : ParkingService peut l'appeler sous le verrou
     * d'un parking, pour que l'ordre des alertes suive l'ordre des changements d'état.
     */
    public void publishAlert(HistoryType type, String parkingId, String message) {
        int max = settings.get(SettingsService.ALERTS_MEMORY_MAX);
        synchronized (this) {
            // Une alerte de fin désactive l'alerte de début encore active pour ce parking (README, partie 3).
            // Alert est immuable : on remplace l'objet par une copie avec active = false.
            HistoryType start = startOf(type);
            if (start != null) {
                for (int i = 0; i < recent.size(); i++) {
                    Alert a = recent.get(i);
                    if (a.active() && a.type() == start && Objects.equals(a.parkingId(), parkingId)) {
                        recent.set(i, new Alert(a.time(), a.type(), a.parkingId(), a.message(), false));
                    }
                }
            }
            recent.add(0, new Alert(System.currentTimeMillis(), type, parkingId, message, isStart(type)));
            while (recent.size() > max) recent.remove(recent.size() - 1);
        }
        Log.info("NOTIFICATION [" + type + "] " + parkingId + " - " + message);
    }

    /** Les alertes les plus récentes d'abord, champ active compris. */
    public synchronized List<Alert> listAlerts() {
        return new ArrayList<>(recent);
    }

    /** Alertes qui restent actives jusqu'à leur alerte de fin. */
    private static boolean isStart(HistoryType type) {
        return type == HistoryType.COMPLET || type == HistoryType.ALERTE_SEUIL || type == HistoryType.AGENT_INACTIF;
    }

    /** Pour une alerte de fin, le type d'alerte qu'elle termine ; null sinon. */
    private static HistoryType startOf(HistoryType end) {
        switch (end) {
            case PLACES_DISPONIBLES: return HistoryType.COMPLET;
            case ALERTE_SEUIL_LEVEE: return HistoryType.ALERTE_SEUIL;
            case AGENT_RECONNECTE:   return HistoryType.AGENT_INACTIF;
            default:                 return null;
        }
    }
}
