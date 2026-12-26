package ma.parknet.server;

import ma.parknet.common.*;
import ma.parknet.server.api.*;
import ma.parknet.server.network.*;
import ma.parknet.server.rmi.ParkNetRemoteImpl;
import ma.parknet.server.service.*;

import java.nio.file.Path;
import java.rmi.Naming;
import java.rmi.registry.*;

/** Point d'entrée du serveur central ParkNet. */
public class CentralServer {
    // Référence forte : empêche le ramasse-miettes de supprimer le registre et l'objet RMI.
    private static Registry registry;
    private static ParkNetRemoteImpl remote;

    public static void main(String[] args) throws Exception {
        Config cfg = new Config(args.length > 0 ? args[0] : "config/server.properties");
        Path data = Path.of(cfg.str("data.dir", "data"));

        // Réglages modifiables par l'administrateur : créés en premier, tous les services les lisent
        SettingsService settings = new SettingsService(cfg);
        HistoryService history = new HistoryService(data, settings);
        settings.bind(history);
        NotificationService notifications = new NotificationService(settings);
        AuthService auth = new AuthService(cfg, settings);
        ParkingService parkings = new ParkingService(history, notifications, settings);

        TcpServer tcp = new TcpServer(cfg.integer("tcp.port", 9001), settings);
        ReservationService reservations = new ReservationService(parkings, tcp, history, notifications, settings);
        tcp.bind(parkings, reservations);
        auth.bind(reservations);
        parkings.start(reservations);

        UdpServer udp = new UdpServer(cfg.integer("udp.port", 9000), parkings);
        new Thread(tcp, "tcp-acceptor").start();
        new Thread(udp, "udp-receiver").start();

        System.setProperty("java.rmi.server.hostname", cfg.str("rmi.hostname", "127.0.0.1"));
        int rmiPort = cfg.integer("rmi.port", 1099);
        registry = LocateRegistry.createRegistry(rmiPort);
        remote = new ParkNetRemoteImpl(cfg.integer("rmi.object.port", 1100), auth, parkings, reservations, history, settings);
        Naming.rebind("rmi://localhost:" + rmiPort + "/ParkNet", remote);
        Log.info("Service RMI disponible : rmi://localhost:" + rmiPort + "/ParkNet");

        new RestController(cfg, auth, parkings, reservations, history, notifications, tcp, settings).start();
    }
}
