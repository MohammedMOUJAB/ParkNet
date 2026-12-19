package ma.parknet.server.network;

import ma.parknet.common.*;
import ma.parknet.server.service.ParkingService;

import java.io.IOException;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.*;

/** Réception des états périodiques : un thread d'écoute + un pool de threads de traitement. */
public class UdpServer implements Runnable {
    private final DatagramSocket socket;
    private final ParkingService parkings;
    private final ExecutorService workers = Executors.newFixedThreadPool(4);

    public UdpServer(int port, ParkingService parkings) throws SocketException {
        this.socket = new DatagramSocket(port);
        this.parkings = parkings;
    }

    @Override public void run() {
        Log.info("Serveur UDP à l'écoute sur le port " + socket.getLocalPort());
        byte[] buf = new byte[65_507];
        while (!socket.isClosed()) {
            try {
                DatagramPacket packet = new DatagramPacket(buf, buf.length);
                socket.receive(packet);
                String json = new String(packet.getData(), 0, packet.getLength(), StandardCharsets.UTF_8);
                workers.execute(() -> handle(json));
            } catch (IOException e) {
                Log.info("Erreur UDP : " + e.getMessage());
            }
        }
    }

    private void handle(String json) {
        try {
            Map<String, Object> m = Json.parseObject(json);
            Object seq = m.get("seq");
            if (!(seq instanceof Number n)) return;
            parkings.onState(Json.getString(m, "parkingId"), Json.getString(m, "session"),
                    n.longValue(), Json.getString(m, "places"));
        } catch (RuntimeException e) {
            Log.info("Datagramme ignoré : " + e.getMessage());
        }
    }
}
