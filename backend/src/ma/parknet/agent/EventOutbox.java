package ma.parknet.agent;

import java.util.LinkedList;
import java.util.Map;
import ma.parknet.common.Json;
import ma.parknet.common.Log;
import ma.parknet.common.Protocol;

/**
 * File des événements à envoyer au serveur (patron producteur / consommateur).
 * Producteurs : simulation, lecteur TCP, console. Consommateur : le thread tcp-writer.
 * Elle découple la simulation du réseau et garde les événements pendant une coupure.
 */
public class EventOutbox {
    private final LinkedList<Map<String, Object>> queue = new LinkedList<>();
    private final int capacity;

    public EventOutbox(int capacity) { this.capacity = capacity; }

    public synchronized void publish(String event, String message) {
        if (queue.size() >= capacity) {
            queue.removeFirst();
            Log.info("File d'événements pleine : le plus ancien est abandonné");
        }
        queue.addLast(Json.obj("type", Protocol.TYPE_EVENT, "event", event, "message", message));
        notifyAll();
    }

    /** Publie FULL ou SPACE_AVAILABLE si l'état « complet » vient de changer. */
    public void reportFullTransition(ParkingLot lot) {
        switch (lot.pollFullTransition()) {
            case BECAME_FULL -> publish(Protocol.EVENT_FULL, "Le parking est complet");
            case BECAME_AVAILABLE -> publish(Protocol.EVENT_SPACE_AVAILABLE, "Des places sont de nouveau disponibles");
            case NONE -> { }
        }
    }

    /** Bloque tant que la file est vide. Le message reste en tête jusqu'à removeIfHead. */
    public synchronized Map<String, Object> awaitHead() throws InterruptedException {
        while (queue.isEmpty()) wait();
        return queue.getFirst();
    }

    /** Ne retire que si le message est toujours en tête : publish a pu supprimer le plus ancien entre-temps. */
    public synchronized void removeIfHead(Map<String, Object> sent) {
        if (!queue.isEmpty() && queue.getFirst() == sent) queue.removeFirst();
    }
}
