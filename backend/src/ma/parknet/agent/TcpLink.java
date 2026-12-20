package ma.parknet.agent;

import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import ma.parknet.common.Json;

/**
 * Connexion TCP courante vers le serveur, partagée par tcp-reader (REGISTER, ACK) et tcp-writer (événements).
 * « Prête » veut dire : REGISTERED reçu. Tant qu'elle ne l'est pas, tcp-writer attend, car le serveur
 * exige REGISTER en premier message.
 */
public class TcpLink {
    private volatile Socket socket;
    private volatile PrintWriter writer;
    private boolean ready = false;

    public synchronized void attach(Socket s) throws IOException {
        writer = new PrintWriter(new OutputStreamWriter(s.getOutputStream(), StandardCharsets.UTF_8), true);
        socket = s;
    }

    public synchronized void markReady() {
        if (writer == null) return;
        ready = true;
        notifyAll();
    }

    public synchronized void awaitReady() throws InterruptedException {
        while (!ready) wait();
    }

    /**
     * Une seule ligne à la fois : deux threads écrivent sur le même flux, synchronized(w) évite l'entrelacement.
     * Une erreur d'écriture ferme la connexion, ce qui déclenche la reconnexion par tcp-reader.
     */
    public boolean send(Map<String, Object> message) {
        PrintWriter w = writer;
        if (w == null) return false;
        boolean failed;
        synchronized (w) {
            w.println(Json.stringify(message));
            failed = w.checkError();
        }
        if (failed) close();
        return !failed;
    }

    /** Idempotente. Fermer le socket débloque tcp-reader s'il attend dans readLine(). */
    public synchronized void close() {
        ready = false;
        Socket s = socket;
        socket = null;
        writer = null;
        if (s != null) {
            try { s.close(); } catch (IOException ignored) { }
        }
    }
}
