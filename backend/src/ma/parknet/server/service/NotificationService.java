package ma.parknet.server.service;

import java.util.*;
import java.util.function.Consumer;
import ma.parknet.common.Json;
import ma.parknet.common.Log;

/** Notifications (parking complet, agent inactif, alertes...) + diffusion aux abonnés (patron Observateur). */
public class NotificationService {

    // Historique des 200 dernières notifications — protégé par synchronized(this)
    private final Deque<Map<String, Object>> recent = new ArrayDeque<>();

    // Liste des abonnés — protégée par synchronized(listeners)
    private final List<Consumer<Map<String, Object>>> listeners = new ArrayList<>();

    private long nextId = 1;

    public void subscribe(Consumer<Map<String, Object>> l) {
        synchronized (listeners) {
            listeners.add(l);
        }
    }

    public void publishAlert(String type, String parkingId, String message) {
        // 1. Construire et stocker la notification
        Map<String, Object> n;
        synchronized (this) {
            n = Json.obj("id", nextId++, "time", System.currentTimeMillis(),
                    "type", type, "parkingId", parkingId, "message", message);
            recent.addFirst(n);
            if (recent.size() > 200) recent.removeLast();
        }

        Log.info("NOTIFICATION [" + type + "] " + parkingId + " - " + message);

        // 2. Diffuser aux abonnés — copie de la liste pour éviter de tenir le verrou pendant les appels
        List<Consumer<Map<String, Object>>> snapshot;
        synchronized (listeners) {
            snapshot = new ArrayList<>(listeners);
        }
        Map<String, Object> msg = Json.obj("kind", "notification", "data", n);
        for (Consumer<Map<String, Object>> l : snapshot) {
            l.accept(msg);
        }
    }

    /** Signale aux interfaces que l'état a changé. */
    public void stateChanged() {
        List<Consumer<Map<String, Object>>> snapshot;
        synchronized (listeners) {
            snapshot = new ArrayList<>(listeners);
        }
        Map<String, Object> msg = Json.obj("kind", "update");
        for (Consumer<Map<String, Object>> l : snapshot) {
            l.accept(msg);
        }
    }

    public synchronized List<Map<String, Object>> listAlerts() {
        return new ArrayList<>(recent);
    }
}
