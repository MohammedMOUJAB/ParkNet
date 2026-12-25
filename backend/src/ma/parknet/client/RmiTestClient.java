package ma.parknet.client;

import ma.parknet.common.Protocol;
import ma.parknet.server.model.*;
import ma.parknet.server.rmi.ParkNetRemote;
import ma.parknet.server.service.ServiceException;

import java.rmi.registry.LocateRegistry;
import java.util.*;

/**
 * Client Java de test RMI : démontre les services RMI depuis la console.
 * Inclut le test de concurrence (option 8) : N threads tentent de réserver
 * la même place simultanément — résultat attendu : 1 succès, N-1 refus.
 * Conforme au cours : new Thread(...).start(), wait()/notifyAll(), synchronized.
 */
public class RmiTestClient {
    private final ParkNetRemote api;
    private final String token;
    private final Scanner in = new Scanner(System.in);

    RmiTestClient(ParkNetRemote api, String token) {
        this.api = api;
        this.token = token;
    }

    public static void main(String[] args) throws Exception {
        String host = args.length > 0 ? args[0] : "127.0.0.1";
        int port = args.length > 1 ? Integer.parseInt(args[1]) : 1099;
        ParkNetRemote api = (ParkNetRemote) LocateRegistry.getRegistry(host, port).lookup("ParkNet");
        String token = api.login("admin", System.getProperty("password", "admin123"));
        System.out.println("Connecté au service RMI ParkNet (" + host + ":" + port + ")");
        new RmiTestClient(api, token).menu();
    }

    private String ask(String label) {
        System.out.print(label + " : ");
        return in.nextLine().trim();
    }

    private void menu() throws Exception {
        while (true) {
            System.out.println("\n===== ParkNet - client de test RMI =====");
            System.out.println(" 1. Lister les parkings");
            System.out.println(" 2. Réserver une place");
            System.out.println(" 3. Lister les réservations");
            System.out.println(" 4. Signaler l'arrivée (check-in)");
            System.out.println(" 5. Libérer une place");
            System.out.println(" 6. Annuler une réservation");
            System.out.println(" 7. Historique (15 dernières lignes)");
            System.out.println(" 8. TEST : 50 réservations simultanées de la même place");
            System.out.println(" 0. Quitter");
            try {
                String choix = ask("Choix");
                if ("1".equals(choix)) {
                    for (ParkingInfo p : api.listParkings(token))
                        System.out.printf("  %-11s %-28s %3d/%3d libres  %5.1f %%  %s%n",
                                p.parkingId(), p.name(), p.availablePlaces(), p.totalPlaces(),
                                p.occupancyRate(), p.status());

                } else if ("2".equals(choix)) {
                    System.out.println("  OK : " + api.reserve(token,
                            ask("Parking (ex. PARKING_01)"),
                            Integer.parseInt(ask("Numéro de place")),
                            ask("Immatriculation")));

                } else if ("3".equals(choix)) {
                    for (Reservation r : api.listReservations(token))
                        System.out.println("  " + r);

                } else if ("4".equals(choix)) {
                    System.out.println("  OK : " + api.checkIn(token, ask("Id réservation")));

                } else if ("5".equals(choix)) {
                    System.out.println("  OK : " + api.release(token, ask("Id réservation")));

                } else if ("6".equals(choix)) {
                    System.out.println("  OK : " + api.cancel(token, ask("Id réservation")));

                } else if ("7".equals(choix)) {
                    for (HistoryEntry e : api.history(token, 15))
                        System.out.printf("  %tT  %-17s %-11s %s%n",
                                e.time(), e.type(), e.parkingId(), e.message());

                } else if ("8".equals(choix)) {
                    race();

                } else if ("0".equals(choix)) {
                    return;

                } else {
                    System.out.println("  Choix invalide");
                }
            } catch (ServiceException | NumberFormatException e) {
                System.out.println("  Refusé : " + e.getMessage());
            }
        }
    }

    // ---------------------------------------------------------------------------
    // Test de concurrence — conforme au cours : new Thread() + wait() / notifyAll()
    // ---------------------------------------------------------------------------

    /** Objet partagé entre les threads du test de concurrence. */
    private static class RaceState {
        boolean go = false;       // drapeau de départ
        int ok = 0;               // réservations acceptées
        int refused = 0;          // réservations refusées
        int errors = 0;           // erreurs réseau
        int ready = 0;            // threads prêts
        final List<Reservation> won = new ArrayList<>();
    }

    private void race() throws Exception {
        // Trouver un parking en ligne avec au moins une place libre
        ParkingInfo target = null;
        for (ParkingInfo p : api.listParkings(token)) {
            if (p.status() != ParkingStatus.INACTIF && p.availablePlaces() > 0) { target = p; break; }
        }
        if (target == null) {
            System.out.println("  Aucun parking en ligne avec une place libre.");
            return;
        }

        String parkingId = target.parkingId();
        int place = target.places().lastIndexOf(Protocol.STATE_FREE) + 1;
        int n = 50;
        System.out.println("  " + n + " threads tentent de réserver la place "
                + place + " de " + parkingId + " en même temps...");

        RaceState state = new RaceState();

        // Créer et démarrer N threads — conforme au cours
        Thread[] threads = new Thread[n];
        for (int i = 0; i < n; i++) {
            final int num = i;
            threads[i] = new Thread(new Runnable() {
                public void run() {
                    // Signaler que ce thread est prêt
                    synchronized (state) {
                        state.ready++;
                        state.notifyAll();
                        // Attendre le signal de départ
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
                        Reservation r = api.reserve(token, parkingId, place, "TEST-" + num);
                        synchronized (state) {
                            state.ok++;
                            state.won.add(r);
                        }
                    } catch (ServiceException e) {
                        synchronized (state) { state.refused++; }
                    } catch (Exception e) {
                        synchronized (state) { state.errors++; }
                    }
                }
            }, "race-" + i);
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
            // Donner le signal de départ à tous en même temps
            state.go = true;
            state.notifyAll();
        }

        // Attendre la fin de tous les threads
        for (Thread t : threads) t.join();

        // Afficher les résultats
        System.out.println("  Réservations acceptées : " + state.ok);
        System.out.println("  Réservations refusées  : " + state.refused);
        System.out.println("  Erreurs réseau         : " + state.errors);
        if (state.ok == 1 && state.errors == 0) {
            System.out.println("  RÉSULTAT : SUCCÈS - aucune double réservation.");
        } else if (state.ok > 1) {
            System.out.println("  RÉSULTAT : ÉCHEC - double réservation détectée !");
        } else {
            System.out.println("  RÉSULTAT : non concluant, relancez le test.");
        }

        // Annuler la réservation gagnante pour remettre le parking dans son état initial
        synchronized (state) {
            for (Reservation r : state.won) {
                try { api.cancel(token, r.id); }
                catch (ServiceException ignored) {}
            }
        }
    }
}
