package ma.parknet.agent;

import java.util.Arrays;
import java.util.Map;
import java.util.Random;
import ma.parknet.common.Protocol;

/**
 * Places du parking, partagées par trois threads : la simulation (entrées/sorties),
 * le lecteur TCP (ordres du serveur) et l'envoi UDP (lecture de l'état).
 * Toute méthode qui lit ou écrit le tableau est synchronized : un ordre du serveur et une entrée
 * simulée sur la même place ne peuvent pas s'exécuter en même temps.
 */
public class ParkingLot {

    public enum FullTransition { NONE, BECAME_FULL, BECAME_AVAILABLE }

    private final char[] places;
    private final Random random = new Random();
    private boolean wasFull = false;

    public ParkingLot(int total) {
        places = new char[total];
        Arrays.fill(places, Protocol.STATE_FREE);
    }

    public int total() { return places.length; }

    public synchronized String snapshot() { return new String(places); }

    public synchronized int count(char state) {
        int n = 0;
        for (char c : places) if (c == state) n++;
        return n;
    }

    /** Compte dans un instantané déjà pris : évite de mélanger deux lectures faites à des moments différents. */
    public static int countIn(String snapshot, char state) {
        int n = 0;
        for (int i = 0; i < snapshot.length(); i++) if (snapshot.charAt(i) == state) n++;
        return n;
    }

    /** @return le numéro (1..N) de la place occupée, ou -1 si aucune place libre */
    public synchronized int occupyRandom() { return swapRandom(Protocol.STATE_FREE, Protocol.STATE_OCCUPIED); }

    /** Ne touche jamais aux places réservées ou utilisées par un titulaire. @return le numéro libéré, ou -1 */
    public synchronized int freeRandom() { return swapRandom(Protocol.STATE_OCCUPIED, Protocol.STATE_FREE); }

    /**
     * Applique un ordre du serveur de façon atomique.
     * Le test « la place est libre » et le changement d'état se font sous le même verrou :
     * c'est ce qui rend le refus fiable quand une entrée simulée arrive en même temps qu'une réservation.
     *
     * @return null si l'ordre est appliqué, sinon la raison du refus (renvoyée au serveur dans l'ACK)
     */
    public synchronized String apply(String action, int place) {
        if (action == null) return "Action absente";
        if (place < 1 || place > places.length) return "Place inexistante";
        int i = place - 1;
        return switch (action) {
            case Protocol.ACTION_RESERVE ->
                    transition(i, Protocol.STATE_FREE, Protocol.STATE_RESERVED, "Cette place vient d'être occupée");
            case Protocol.ACTION_CHECK_IN ->
                    transition(i, Protocol.STATE_RESERVED, Protocol.STATE_IN_USE, "La place n'est pas à l'état réservé");
            case Protocol.ACTION_FREE -> release(i);
            default -> "Action inconnue : " + action;
        };
    }

    /** Après (re)connexion, le serveur fait foi pour les réservations : on aligne les places R et U sur sa liste. */
    public synchronized void sync(Map<Integer, Character> reservations) {
        for (int i = 0; i < places.length; i++) {
            Character state = reservations.get(i + 1);
            if (state != null) places[i] = state;
            else if (places[i] == Protocol.STATE_RESERVED || places[i] == Protocol.STATE_IN_USE) places[i] = Protocol.STATE_FREE;
        }
    }

    /**
     * Signale le passage à « complet » ou le retour de places libres, une seule fois par changement.
     * Le test et la mise à jour de wasFull sont atomiques : deux threads ne peuvent pas annoncer le même événement.
     */
    public synchronized FullTransition pollFullTransition() {
        boolean full = count(Protocol.STATE_FREE) == 0;
        if (full == wasFull) return FullTransition.NONE;
        wasFull = full;
        return full ? FullTransition.BECAME_FULL : FullTransition.BECAME_AVAILABLE;
    }

    private int swapRandom(char from, char to) {
        int candidates = count(from);
        if (candidates == 0) return -1;
        int k = random.nextInt(candidates);
        for (int i = 0; i < places.length; i++) {
            if (places[i] == from && k-- == 0) {
                places[i] = to;
                return i + 1;
            }
        }
        return -1;
    }

    private String transition(int i, char from, char to, String refusal) {
        if (places[i] != from) return refusal;
        places[i] = to;
        return null;
    }

    private String release(int i) {
        if (places[i] == Protocol.STATE_RESERVED || places[i] == Protocol.STATE_IN_USE) places[i] = Protocol.STATE_FREE;
        return null;
    }
}
