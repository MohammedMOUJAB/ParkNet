package ma.parknet.server;

import ma.parknet.common.*;
import ma.parknet.server.api.*;
import ma.parknet.server.network.*;
import ma.parknet.server.rmi.ParkNetRemoteImpl;
import ma.parknet.server.service.*;

import java.nio.file.Path;
import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;

/** Point d'entrée du serveur central ParkNet. */
public class CentralServer {
    // Référence forte : empêche le ramasse-miettes de supprimer le registre et l'objet RMI.
    private static Registry registry;
    private static ParkNetRemoteImpl remote;

    public static void main(String[] args) throws Exception {
        Config cfg = new Config(args.length > 0 ? args[0] : "config/server.properties");
        Path data = Path.of(cfg.str("data.dir", "data"));

        HistoryService history = new HistoryService(data);
        NotificationService notifications = new NotificationService();
        AuthService auth = new AuthService(data);
        ParkingService parkings = new ParkingService(history, notifications,
                cfg.integer("agent.timeout.seconds", 10), cfg.integer("alert.threshold", 85));

        TcpServer tcp = new TcpServer(cfg.integer("tcp.port", 9001));
        ReservationService reservations = new ReservationService(parkings, tcp, history, notifications,
                cfg.integer("reservation.expire.minutes", 15));
        tcp.bind(parkings, reservations);
        parkings.start(reservations);

        UdpServer udp = new UdpServer(cfg.integer("udp.port", 9000), parkings);
        new Thread(tcp, "tcp-acceptor").start();
        new Thread(udp, "udp-receiver").start();

        int wsPort = cfg.integer("ws.port", 8081);
        new Thread(new WebSocketServer(wsPort, auth, notifications), "ws-acceptor").start();

        System.setProperty("java.rmi.server.hostname", cfg.str("rmi.hostname", "127.0.0.1"));
        int rmiPort = cfg.integer("rmi.port", 1099);
        registry = LocateRegistry.createRegistry(rmiPort);
        remote = new ParkNetRemoteImpl(cfg.integer("rmi.object.port", 1100), auth, parkings, reservations, history);
        registry.rebind("ParkNet", remote);
        Log.info("Service RMI disponible : rmi://localhost:" + rmiPort + "/ParkNet");

        new RestController(cfg.integer("http.port", 8080), wsPort, Path.of(cfg.str("web.dir", "frontend/dist")),
                auth, parkings, reservations, history, notifications, tcp).start();
    }
}
