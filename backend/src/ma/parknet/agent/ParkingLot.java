package ma.parknet.agent;

import java.util.Random;

/**
 * Ressource partagée de l'agent : les places du parking.
 * Elle est modifiée par le thread de simulation ET par le thread TCP (ordres du serveur),
 * et lue par le thread UDP : toutes les méthodes sont donc synchronized.
 *
 * États : F = libre, O = occupée, R = réservée, U = occupée par le titulaire d'une réservation.
 */
public class ParkingLot {
    private final char[] places;
    private final Random random = new Random();

    public ParkingLot(int total) {
        places = new char[total];
        java.util.Arrays.fill(places, 'F');
    }

    public synchronized String snapshot() { return new String(places); }

    public synchronized int count(char state) {
        int n = 0;
        for (char c : places) if (c == state) n++;
        return n;
    }

    public int total() { return places.length; }

    /** Occupe une place libre au hasard. Retourne son numéro (1..N) ou -1. */
    public synchronized int occupyRandom() { return swapRandom('F', 'O'); }

    /** Libère une place occupée (non réservée) au hasard. Retourne son numéro ou -1. */
    public synchronized int freeRandom() { return swapRandom('O', 'F'); }

    private int swapRandom(char from, char to) {
        int n = count(from);
        if (n == 0) return -1;
        int k = random.nextInt(n);
        for (int i = 0; i < places.length; i++) {
            if (places[i] == from && k-- == 0) {
                places[i] = to;
                return i + 1;
            }
        }
        return -1;
    }

    /**
     * Applique un ordre du serveur de façon atomique.
     * Retourne null en cas de succès, sinon la raison du refus.
     */
    public synchronized String apply(String action, int place) {
        if (place < 1 || place > places.length) return "Place inexistante";
        int i = place - 1;
        switch (action) {
            case "RESERVE":
                if (places[i] != 'F') return "Cette place vient d'être occupée";
                places[i] = 'R';
                return null;
            case "CHECK_IN":
                if (places[i] != 'R') return "La place n'est pas à l'état réservé";
                places[i] = 'U';
                return null;
            case "FREE":
                if (places[i] == 'R' || places[i] == 'U') places[i] = 'F';
                return null;
            default:
                return "Action inconnue : " + action;
        }
    }

    /** Resynchronisation après (re)connexion : le serveur fait foi pour les réservations. */
    public synchronized void sync(java.util.Map<Integer, Character> reservations) {
        for (int i = 0; i < places.length; i++) {
            Character s = reservations.get(i + 1);
            if (s != null) places[i] = s;
            else if (places[i] == 'R' || places[i] == 'U') places[i] = 'F';
        }
    }
}
