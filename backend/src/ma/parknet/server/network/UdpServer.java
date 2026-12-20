package ma.parknet.server.network;

import java.io.IOException;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import ma.parknet.common.*;
import ma.parknet.server.service.ParkingService;

/** Réception des états périodiques : un seul thread d'écoute, traitement direct. */
public class UdpServer implements Runnable {
    private final DatagramSocket socket;
    private final ParkingService parkings;
    private volatile boolean running = true;

    public UdpServer(int port, ParkingService parkings) throws SocketException {
        this.socket = new DatagramSocket(port);
        this.parkings = parkings;
    }

    /** Arrêt propre : stoppe la boucle et ferme le socket. */
    public void stop() {
        running = false;
        socket.close();
    }

    @Override public void run() {
        Log.info("Serveur UDP à l'écoute sur le port " + socket.getLocalPort());
        byte[] buf = new byte[65_507];
        while (running) {
            try {
                DatagramPacket packet = new DatagramPacket(buf, buf.length);
                socket.receive(packet);
                String json = new String(packet.getData(), 0, packet.getLength(), StandardCharsets.UTF_8);
                handle(json);
            } catch (IOException e) {
                if (running) Log.info("Erreur UDP : " + e.getMessage());
            }
        }
        Log.info("Serveur UDP arrêté.");
    }

    private void handle(String json) {
        try {
            Map<String, Object> m = Json.parseObject(json);
            Object seq = m.get("seq");
            if (!(seq instanceof Number)) return;
            Number n = (Number) seq;
            parkings.onState(Json.getString(m, "parkingId"), Json.getString(m, "session"),
                    n.longValue(), Json.getString(m, "places"));
        } catch (RuntimeException e) {
            Log.info("Datagramme ignoré : " + e.getMessage());
        }
    }
}
