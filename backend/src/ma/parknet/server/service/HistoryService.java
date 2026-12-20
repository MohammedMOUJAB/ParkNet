package ma.parknet.server.service;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import ma.parknet.common.Log;
import ma.parknet.server.model.HistoryEntry;
import ma.parknet.server.model.HistoryType;

/**
 * Historique des opérations.
 * Patron producteur / consommateur conforme au cours :
 *   - Les threads producteurs appellent add() → déposent dans une file en mémoire
 *     et réveillent le thread consommateur via notifyAll().
 *   - Le thread consommateur (history-writer) attend via wait() et écrit sur disque.
 */
public class HistoryService {
    private static final DateTimeFormatter F = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    // File en mémoire — protégée par synchronized(this)
    private final Deque<HistoryEntry> entries = new ArrayDeque<>();

    // File d'attente pour l'écriture disque — patron producteur/consommateur
    // protégée par synchronized(toWrite)
    private final Deque<HistoryEntry> toWrite = new ArrayDeque<>();

    private final Path file;
    private final SettingsService settings;   // nombre de lignes gardées en mémoire (history.memory.max)

    public HistoryService(Path dataDir, SettingsService settings) throws IOException {
        this.settings = settings;
        Files.createDirectories(dataDir);
        file = dataDir.resolve("history.tsv");

        // Chargement de l'historique existant au démarrage
        if (Files.exists(file)) {
            int skipped = 0;
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                String[] c = line.split("\t", 5);
                try {
                    if (c.length != 5) throw new IllegalArgumentException("5 colonnes attendues");
                    HistoryEntry e = new HistoryEntry(Long.parseLong(c[0]), HistoryType.valueOf(c[1]), c[2], c[3], c[4]);
                    int max = settings.get(SettingsService.HISTORY_MEMORY_MAX);
                    synchronized (this) { remember(e, max); }
                } catch (IllegalArgumentException e) {
                    skipped++;   // date illisible ou type absent de HistoryType (ancien format)
                }
            }
            // Une seule ligne de journal, pour ne pas en écrire des milliers
            if (skipped > 0) {
                Log.info(skipped + " ligne(s) de " + file + " ignorée(s) : format ou type d'historique inconnu."
                        + " Renommez ce fichier pour repartir d'un historique vide.");
            }
        }

        // Démarrage du thread consommateur — conforme au cours
        Thread writer = new Thread(new WriterThread(), "history-writer");
        writer.setDaemon(true);
        writer.start();
    }

    // ---------------------------------------------------------------------------
    // Thread consommateur — écrit les entrées sur disque
    // ---------------------------------------------------------------------------
    private class WriterThread implements Runnable {
        @Override public void run() {
            Log.info("Thread history-writer démarré.");
            while (true) {
                List<HistoryEntry> batch = new ArrayList<>();

                // Attendre qu'une entrée soit disponible — wait() / notifyAll() du cours
                synchronized (toWrite) {
                    while (toWrite.isEmpty()) {
                        try {
                            toWrite.wait();
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            return;
                        }
                    }
                    // Vider toute la file d'un coup pour limiter les accès disque
                    while (!toWrite.isEmpty()) {
                        batch.add(toWrite.pollFirst());
                    }
                }

                // Écriture sur disque hors du bloc synchronized
                try (BufferedWriter w = Files.newBufferedWriter(file, StandardCharsets.UTF_8,
                        StandardOpenOption.CREATE, StandardOpenOption.APPEND)) {
                    for (HistoryEntry e : batch) {
                        w.write(e.time() + "\t" + e.type() + "\t" + e.parkingId()
                                + "\t" + e.username() + "\t" + e.message());
                        w.newLine();
                    }
                } catch (IOException ex) {
                    Log.info("Écriture de l'historique impossible : " + ex.getMessage());
                }
            }
        }
    }

    // ---------------------------------------------------------------------------
    // Méthodes appelées par les threads producteurs
    // ---------------------------------------------------------------------------

    /**
     * Ajoute une entrée en mémoire. Appelée sous synchronized(this).
     * @param max limite lue AVANT de prendre le verrou : HistoryService ne tient jamais son verrou
     *            en appelant SettingsService (qui, lui, écrit dans l'historique sous son verrou).
     */
    private void remember(HistoryEntry e, int max) {
        entries.addFirst(e);
        // while et non if : si l'administrateur baisse la limite, l'excédent part dès l'ajout suivant
        while (entries.size() > max) entries.removeLast();
    }

    /**
     * Appelée par tous les services pour enregistrer un événement.
     * Ajoute en mémoire ET dépose dans la file d'écriture disque.
     */
    public HistoryEntry addEntry(HistoryType type, String parkingId, String username, String message) {
        int max = settings.get(SettingsService.HISTORY_MEMORY_MAX);
        HistoryEntry e;
        // Mémoire et file d'écriture sous le même verrou : deux entrées simultanées
        // apparaissent dans le même ordre à l'écran et dans le fichier.
        synchronized (this) {
            e = new HistoryEntry(System.currentTimeMillis(), type,
                    clean(parkingId), clean(username), clean(message));
            remember(e, max);
            // Déposer dans la file et réveiller le thread consommateur
            synchronized (toWrite) {
                toWrite.addLast(e);
                toWrite.notifyAll();
            }
        }
        return e;
    }

    private static String clean(String s) {
        return s == null ? "" : s.replaceAll("[\\t\\r\\n]", " ");
    }

    // ---------------------------------------------------------------------------
    // Lecture de l'historique
    // ---------------------------------------------------------------------------

    /** Entrées les plus récentes d'abord. type null / parkingId vide = pas de filtre. */
    public synchronized List<HistoryEntry> listEntries(HistoryType type, String parkingId, int limit) {
        List<HistoryEntry> out = new ArrayList<>();
        for (HistoryEntry e : entries) {
            if (out.size() >= limit) break;
            if (type != null && type != e.type()) continue;
            if (parkingId != null && !parkingId.isEmpty() && !parkingId.equals(e.parkingId())) continue;
            out.add(e);
        }
        return out;
    }

    public String exportCsv() {
        StringBuilder sb = new StringBuilder("\uFEFFDate;Type;Parking;Utilisateur;Message\r\n");
        for (HistoryEntry e : listEntries(null, null, settings.get(SettingsService.HISTORY_MEMORY_MAX))) {
            sb.append(F.format(Instant.ofEpochMilli(e.time()).atZone(ZoneId.systemDefault()))).append(';')
              .append(csv(e.type().name())).append(';').append(csv(e.parkingId())).append(';')
              .append(csv(e.username())).append(';').append(csv(e.message())).append("\r\n");
        }
        return sb.toString();
    }

    public static String csv(String s) {
        if (s == null) return "";
        if (!s.isEmpty() && "=+-@".indexOf(s.charAt(0)) >= 0) s = "'" + s;  // anti-injection formule Excel
        if (s.matches("(?s).*[;\"\\r\\n].*")) return '"' + s.replace("\"", "\"\"") + '"';
        return s;
    }
}
