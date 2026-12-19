package ma.parknet.server.api;

import ma.parknet.common.*;
import ma.parknet.server.service.*;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;

/**
 * Serveur WebSocket minimal (RFC 6455) écrit avec les sockets Java, pour pousser
 * les notifications en temps réel vers le navigateur. Le jeton de session est
 * passé dans l'URL : ws://hote:8081/?token=...
 */
public class WebSocketServer implements Runnable {
    private static final String GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11";
    private final ServerSocket server;
    private final AuthService auth;
    private final ExecutorService pool = Executors.newCachedThreadPool();
    private final Map<Client, String> clients = new ConcurrentHashMap<>();
    private final ExecutorService broadcaster = Executors.newSingleThreadExecutor(r -> new Thread(r, "ws-broadcast"));

    public WebSocketServer(int port, AuthService auth, NotificationService notifications) throws IOException {
        this.server = new ServerSocket(port);
        this.auth = auth;
        notifications.subscribe(msg -> broadcaster.execute(() -> {
            String text = Json.stringify(msg);
            clients.forEach((c, token) -> {
                try {
                    auth.require(token);
                    c.send(1, text.getBytes(StandardCharsets.UTF_8));
                } catch (IOException | ServiceException e) {
                    clients.remove(c);
                    c.close();
                }
            });
        }));
    }

    @Override public void run() {
        Log.info("Serveur WebSocket à l'écoute sur le port " + server.getLocalPort());
        while (!server.isClosed()) {
            try {
                Socket s = server.accept();
                pool.execute(() -> serve(s));
            } catch (IOException e) {
                Log.info("Erreur WebSocket : " + e.getMessage());
            }
        }
    }

    private void serve(Socket s) {
        Client c = null;
        try (s) {
            s.setSoTimeout(10_000);
            DataInputStream in = new DataInputStream(new BufferedInputStream(s.getInputStream()));
            String request = readLine(in), key = null, token = null, line;
            int headers = 0;
            while (!(line = readLine(in)).isEmpty()) {
                if (++headers > 100) return;
                if (line.toLowerCase().startsWith("sec-websocket-key:")) key = line.substring(18).trim();
            }
            int q = request.indexOf("token=");
            if (q >= 0) token = request.substring(q + 6).split("[ &]")[0];
            OutputStream out = s.getOutputStream();
            try {
                auth.require(token);
            } catch (ServiceException e) {
                out.write("HTTP/1.1 401 Unauthorized\r\nContent-Length: 0\r\n\r\n".getBytes());
                return;
            }
            if (key == null) return;
            String accept = Base64.getEncoder().encodeToString(
                    MessageDigest.getInstance("SHA-1").digest((key + GUID).getBytes(StandardCharsets.US_ASCII)));
            out.write(("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
                    + "Sec-WebSocket-Accept: " + accept + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            out.flush();
            s.setSoTimeout(0);
            c = new Client(s, out);
            clients.put(c, token);
            while (true) {
                int opcode = in.readUnsignedByte() & 0x0F;
                int b = in.readUnsignedByte();
                long len = b & 0x7F;
                if (len == 126) len = in.readUnsignedShort();
                else if (len == 127) len = in.readLong();
                if (len < 0 || len > 65_536 || (b & 0x80) == 0) return;
                byte[] mask = new byte[4];
                in.readFully(mask);
                byte[] data = new byte[(int) len];
                in.readFully(data);
                for (int i = 0; i < data.length; i++) data[i] ^= mask[i % 4];
                if (opcode == 8) return;
                if (opcode == 9) c.send(10, data);
            }
        } catch (Exception e) {
            // déconnexion du navigateur
        } finally {
            if (c != null) clients.remove(c);
        }
    }

    private static String readLine(InputStream in) throws IOException {
        StringBuilder sb = new StringBuilder();
        int ch;
        while ((ch = in.read()) != '\n') {
            if (ch < 0 || sb.length() > 8192) throw new EOFException();
            if (ch != '\r') sb.append((char) ch);
        }
        return sb.toString();
    }

    private record Client(Socket socket, OutputStream out) {
        synchronized void send(int opcode, byte[] payload) throws IOException {
            ByteArrayOutputStream f = new ByteArrayOutputStream();
            f.write(0x80 | opcode);
            if (payload.length < 126) f.write(payload.length);
            else {
                f.write(126);
                f.write(payload.length >>> 8);
                f.write(payload.length & 0xFF);
            }
            f.write(payload);
            out.write(f.toByteArray());
            out.flush();
        }

        void close() {
            try { socket.close(); } catch (IOException ignored) {}
        }
    }
}
