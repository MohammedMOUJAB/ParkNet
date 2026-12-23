package ma.parknet.agent;

import java.util.LinkedList;
import java.util.Map;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;
import ma.parknet.common.Json;
import ma.parknet.common.Log;
import ma.parknet.common.Protocol;

/**
 * File des événements à envoyer au serveur (patron producteur / consommateur).
 * Producteurs : simulation, lecteur TCP, console. Consommateur : le thread tcp-writer.
 * Elle découple la simulation du réseau et garde les événements pendant une coupure.
 *
 * La file est protégée par un verrou explicite (ReentrantLock). La Condition notEmpty
 * remplace wait()/notifyAll() : await() relâche le verrou, signalAll() réveille le consommateur.
 */
public class EventOutbox {
    private final LinkedList<Map<String, Object>> queue = new LinkedList<>();
    private final int capacity;
    private final Lock lock = new ReentrantLock();
    private final Condition notEmpty = lock.newCondition();

    public EventOutbox(int capacity) { this.capacity = capacity; }

    public void publish(String event, String message) {
        lock.lock();
        try {
            if (queue.size() >= capacity) {
                queue.removeFirst();
                Log.info("File d'événements pleine : le plus ancien est abandonné");
            }
            queue.addLast(Json.obj("type", Protocol.TYPE_EVENT, "event", event, "message", message));
            notEmpty.signalAll();
        } finally {
            lock.unlock();
        }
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
    public Map<String, Object> awaitHead() throws InterruptedException {
        lock.lock();
        try {
            // while et non if : après le réveil, la condition doit être revérifiée
            while (queue.isEmpty()) notEmpty.await();
            return queue.getFirst();
        } finally {
            lock.unlock();
        }
    }

    /** Ne retire que si le message est toujours en tête : publish a pu supprimer le plus ancien entre-temps. */
    public void removeIfHead(Map<String, Object> sent) {
        lock.lock();
        try {
            if (!queue.isEmpty() && queue.getFirst() == sent) queue.removeFirst();
        } finally {
            lock.unlock();
        }
    }
}
