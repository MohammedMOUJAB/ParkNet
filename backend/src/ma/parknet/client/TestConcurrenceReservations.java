package ma.parknet.client;

import ma.parknet.server.model.Reservation;
import ma.parknet.server.rmi.ParkNetRemote;
import ma.parknet.server.service.ServiceException;

import java.rmi.registry.LocateRegistry;

/**
 * Programme de test de concurrence des réservations.
 * Lance N threads qui tentent tous de réserver la même place au même moment.
 * Résultat attendu : 1 réservation acceptée, N-1 refusées.
 * Usage : java -cp out ma.parknet.client.TestConcurrenceReservations <host> <port> <parkingId> <place> <nbThreads>
 * Conforme au cours : new Thread(), wait()/notifyAll(), synchronized.
 */
public class TestConcurrenceReservations {

    /** État partagé entre tous les threads du test. */
    private static class TestState {
        boolean go = false;   // drapeau de départ
        int ready = 0;        // nombre de threads prêts
        int ok = 0;           // réservations acceptées
        int refused = 0;      // réservations refusées
        int errors = 0;       // erreurs réseau
        String wonId = null;  // id de la réservation gagnante
    }

    public static void main(String[] args) throws Exception {
        // Lecture des paramètres
        String host      = args.length > 0 ? args[0] : "127.0.0.1";
        int    rmiPort   = args.length > 1 ? Integer.parseInt(args[1]) : 1099;
        String parkingId = args.length > 2 ? args[2] : "PARKING_01";
        int    place     = args.length > 3 ? Integer.parseInt(args[3]) : 1;
        int    n         = args.length > 4 ? Integer.parseInt(args[4]) : 50;

        System.out.println("=== Test de concurrence des réservations ===");
        System.out.println("Serveur  : " + host + ":" + rmiPort);
        System.out.println("Parking  : " + parkingId + "  place " + place);
        System.out.println("Threads  : " + n);
        System.out.println();

        // Connexion RMI
        ParkNetRemote api = (ParkNetRemote) LocateRegistry.getRegistry(host, rmiPort).lookup("ParkNet");
        String token = api.login("admin", System.getProperty("password", "admin123"));

        TestState state = new TestState();

        // Créer et démarrer N threads — conforme au cours
        Thread[] threads = new Thread[n];
        for (int i = 0; i < n; i++) {
            final int num = i;
            threads[i] = new Thread(new Runnable() {
                public void run() {
                    // Signaler que ce thread est prêt et attendre le signal de départ
                    synchronized (state) {
                        state.ready++;
                        state.notifyAll();
                        while (!state.go) {
                            try { state.wait(); }
                            catch (InterruptedException e) {
                                Thread.currentThread().interrupt();
                                return;
                            }
                        }
                    }

                    // Tenter la réservation
                    try {
                        Reservation r = api.reserve(token, parkingId, place, "CONC-" + num);
                        synchronized (state) {
                            state.ok++;
                            state.wonId = r.id;
                        }
                    } catch (ServiceException e) {
                        synchronized (state) { state.refused++; }
                    } catch (Exception e) {
                        synchronized (state) { state.errors++; }
                    }
                }
            }, "test-" + i);
            threads[i].start();
        }

        // Attendre que tous les threads soient prêts
        synchronized (state) {
            while (state.ready < n) {
                try { state.wait(); }
                catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
            // Donner le signal de départ simultanément à tous
            state.go = true;
            state.notifyAll();
        }

        // Attendre la fin de tous les threads
        for (Thread t : threads) t.join();

        // Afficher les résultats
        System.out.println("Réservations acceptées : " + state.ok);
        System.out.println("Réservations refusées  : " + state.refused);
        System.out.println("Erreurs réseau         : " + state.errors);
        System.out.println();

        if (state.ok == 1 && state.errors == 0) {
            System.out.println("RÉSULTAT : SUCCÈS — aucune double réservation.");
        } else if (state.ok > 1) {
            System.out.println("RÉSULTAT : ÉCHEC — double réservation détectée !");
        } else {
            System.out.println("RÉSULTAT : non concluant — relancez le test.");
        }

        // Annuler la réservation gagnante pour remettre le parking dans son état initial
        if (state.wonId != null) {
            try {
                api.cancel(token, state.wonId);
                System.out.println("Réservation " + state.wonId + " annulée (remise à zéro).");
            } catch (ServiceException e) {
                System.out.println("Impossible d'annuler la réservation : " + e.getMessage());
            }
        }
    }
}
