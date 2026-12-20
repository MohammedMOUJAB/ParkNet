package ma.parknet.agent;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import ma.parknet.common.Config;
import ma.parknet.common.Json;
import ma.parknet.common.Log;
import ma.parknet.common.Protocol;

/**
 * Thread « udp-sender » : envoie l'état du parking au serveur toutes les udp.interval.ms.
 * UDP ne garantit ni l'arrivée ni l'ordre : c'est pour cela que chaque datagramme porte un numéro de séquence
 * (le serveur ignore un numéro déjà vu) et la session reçue à l'enregistrement TCP (le serveur ignore une session inconnue).
 * Rien n'est envoyé sans session, ni pendant une panne simulée : le serveur voit alors l'agent se taire.
 */
public class UdpSenderThread implements Runnable {
    private final String parkingId;
    private final ParkingLot lot;
    private final AgentState state;
    private final String serverHost;
    private final int serverPort;
    private final int intervalMs;
    private long sequence = 0;

    public UdpSenderThread(Config config, String parkingId, ParkingLot lot, AgentState state) {
        this.parkingId = parkingId;
        this.lot = lot;
        this.state = state;
        this.serverHost = config.str("server.host", "127.0.0.1");
        this.serverPort = config.integer("server.udp.port", 9000);
        this.intervalMs = Math.max(100, config.integer("udp.interval.ms", 2000));
    }

    @Override
    public void run() {
        try (DatagramSocket socket = new DatagramSocket()) {
            while (state.isRunning()) {
                String session = state.getSession();
                if (session != null && !state.isInOutage()) send(socket, session);
                if (!state.pause(intervalMs)) return;
            }
        } catch (SocketException e) {
            Log.info("Socket UDP indisponible : " + e.getMessage());
        }
    }

    private void send(DatagramSocket socket, String session) {
        byte[] data = buildMessage(session).getBytes(StandardCharsets.UTF_8);
        try {
            InetAddress server = InetAddress.getByName(serverHost);
            socket.send(new DatagramPacket(data, data.length, server, serverPort));
        } catch (IOException e) {
            Log.info("Envoi UDP impossible : " + e.getMessage());
        }
    }

    /** Un seul instantané des places : les compteurs et la chaîne « places » décrivent le même instant. */
    private String buildMessage(String session) {
        String places = lot.snapshot();
        int free = ParkingLot.countIn(places, Protocol.STATE_FREE);
        int reserved = ParkingLot.countIn(places, Protocol.STATE_RESERVED);
        return Json.stringify(Json.obj(
                "parkingId", parkingId,
                "totalPlaces", places.length(),
                "occupiedPlaces", places.length() - free - reserved,
                "availablePlaces", free,
                "reservedPlaces", reserved,
                "timestamp", LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS).toString(),
                "session", session,
                "seq", ++sequence,
                "places", places));
    }
}
