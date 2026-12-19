package ma.parknet.client;

import ma.parknet.server.model.*;
import ma.parknet.server.rmi.ParkNetRemote;
import ma.parknet.server.service.ServiceException;

import java.rmi.registry.LocateRegistry;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/** Client Java dédié : démontre les services RMI, dont un test de réservations simultanées. */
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
            System.out.println("""

                ===== ParkNet - client de test RMI =====
                 1. Lister les parkings
                 2. Réserver une place
                 3. Lister les réservations
                 4. Signaler l'arrivée (check-in)
                 5. Libérer une place
                 6. Annuler une réservation
                 7. Historique (15 dernières lignes)
                 8. TEST : 50 réservations simultanées de la même place
                 0. Quitter""");
            try {
                switch (ask("Choix")) {
                    case "1" -> {
                        for (ParkingInfo p : api.listParkings(token))
                            System.out.printf("  %-11s %-28s %3d/%3d libres  %5.1f %%  %s%n", p.id(), p.name(),
                                    p.available(), p.total(), p.occupancyRate(), p.online() ? "EN LIGNE" : "INACTIF");
                    }
                    case "2" -> System.out.println("  OK : " + api.reserve(token, ask("Parking (ex. PARKING_01)"),
                            Integer.parseInt(ask("Numéro de place")), ask("Immatriculation")));
                    case "3" -> api.listReservations(token).forEach(r -> System.out.println("  " + r));
                    case "4" -> System.out.println("  OK : " + api.checkIn(token, ask("Id réservation")));
                    case "5" -> System.out.println("  OK : " + api.release(token, ask("Id réservation")));
                    case "6" -> System.out.println("  OK : " + api.cancel(token, ask("Id réservation")));
                    case "7" -> {
                        for (HistoryEntry e : api.history(token, 15))
                            System.out.printf("  %tT  %-17s %-11s %s%n", e.time(), e.type(), e.parkingId(), e.message());
                    }
                    case "8" -> race();
                    case "0" -> { return; }
                    default -> System.out.println("  Choix invalide");
                }
            } catch (ServiceException | NumberFormatException e) {
                System.out.println("  Refusé : " + e.getMessage());
            }
        }
    }

    private void race() throws Exception {
        ParkingInfo target = null;
        for (ParkingInfo p : api.listParkings(token)) if (p.online() && p.available() > 0) { target = p; break; }
        if (target == null) {
            System.out.println("  Aucun parking en ligne avec une place libre.");
            return;
        }
        String id = target.id();
        int place = target.places().lastIndexOf('F') + 1;
        int n = 50;
        System.out.println("  " + n + " threads tentent de réserver la place " + place + " de " + id + " en même temps...");
        ExecutorService pool = Executors.newFixedThreadPool(n);
        CountDownLatch ready = new CountDownLatch(n), go = new CountDownLatch(1);
        AtomicInteger ok = new AtomicInteger(), refused = new AtomicInteger(), errors = new AtomicInteger();
        List<Reservation> won = Collections.synchronizedList(new ArrayList<>());
        for (int i = 0; i < n; i++) {
            int num = i;
            pool.execute(() -> {
                ready.countDown();
                try {
                    go.await();
                    won.add(api.reserve(token, id, place, "TEST-" + num));
                    ok.incrementAndGet();
                } catch (ServiceException e) {
                    refused.incrementAndGet();
                } catch (Exception e) {
                    errors.incrementAndGet();
                }
            });
        }
        ready.await();
        go.countDown();
        pool.shutdown();
        pool.awaitTermination(60, TimeUnit.SECONDS);
        System.out.println("  Réservations acceptées : " + ok);
        System.out.println("  Réservations refusées  : " + refused);
        System.out.println("  Erreurs réseau         : " + errors);
        System.out.println(ok.get() == 1 && errors.get() == 0
                ? "  RÉSULTAT : SUCCÈS - aucune double réservation."
                : ok.get() > 1 ? "  RÉSULTAT : ÉCHEC - double réservation !" : "  RÉSULTAT : non concluant, relancez le test.");
        for (Reservation r : won) api.cancel(token, r.id);
    }
}
