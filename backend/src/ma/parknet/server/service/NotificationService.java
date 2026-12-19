package ma.parknet.server.service;

import ma.parknet.common.Json;
import ma.parknet.common.Log;

import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/** Notifications (parking complet, agent inactif, alertes...) + diffusion aux abonnés (patron Observateur). */
public class NotificationService {
    private final Deque<Map<String, Object>> recent = new ArrayDeque<>();
    private final List<Consumer<Map<String, Object>>> listeners = new CopyOnWriteArrayList<>();
    private long nextId = 1;

    public void subscribe(Consumer<Map<String, Object>> l) { listeners.add(l); }

    public void notify(String type, String parkingId, String message) {
        Map<String, Object> n;
        synchronized (this) {
            n = Json.obj("id", nextId++, "time", System.currentTimeMillis(),
                    "type", type, "parkingId", parkingId, "message", message);
            recent.addFirst(n);
            if (recent.size() > 200) recent.removeLast();
        }
        Log.info("NOTIFICATION [" + type + "] " + parkingId + " - " + message);
        for (Consumer<Map<String, Object>> l : listeners) l.accept(Json.obj("kind", "notification", "data", n));
    }

    /** Signale aux interfaces que l'état a changé. */
    public void stateChanged() {
        for (Consumer<Map<String, Object>> l : listeners) l.accept(Json.obj("kind", "update"));
    }

    public synchronized List<Map<String, Object>> list() { return new ArrayList<>(recent); }
}
