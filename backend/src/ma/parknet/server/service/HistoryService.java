package ma.parknet.server.service;

import ma.parknet.common.Log;
import ma.parknet.server.model.HistoryEntry;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.*;

/**
 * Historique des opérations. Les threads producteurs ne touchent jamais au disque :
 * ils déposent les lignes dans une file, et un thread dédié les écrit (producteur / consommateur).
 */
public class HistoryService {
    private static final int MAX_IN_MEMORY = 10_000;
    private static final DateTimeFormatter F = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final Deque<HistoryEntry> entries = new ArrayDeque<>();
    private final BlockingQueue<HistoryEntry> toWrite = new LinkedBlockingQueue<>();
    private final Path file;

    public HistoryService(Path dataDir) throws IOException {
        Files.createDirectories(dataDir);
        file = dataDir.resolve("history.tsv");
        if (Files.exists(file)) {
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                String[] c = line.split("\t", 5);
                if (c.length != 5) continue;
                try {
                    remember(new HistoryEntry(Long.parseLong(c[0]), c[1], c[2], c[3], c[4]));
                } catch (NumberFormatException ignored) {}
            }
        }
        Thread writer = new Thread(this::writeLoop, "history-writer");
        writer.setDaemon(true);
        writer.start();
    }

    private synchronized void remember(HistoryEntry e) {
        entries.addFirst(e);
        if (entries.size() > MAX_IN_MEMORY) entries.removeLast();
    }

    public HistoryEntry add(String type, String parkingId, String username, String message) {
        HistoryEntry e = new HistoryEntry(System.currentTimeMillis(), type, clean(parkingId), clean(username), clean(message));
        remember(e);
        toWrite.add(e);
        return e;
    }

    private static String clean(String s) {
        return s == null ? "" : s.replaceAll("[\\t\\r\\n]", " ");
    }

    private void writeLoop() {
        while (true) {
            try {
                HistoryEntry e = toWrite.take();
                try (BufferedWriter w = Files.newBufferedWriter(file, StandardCharsets.UTF_8,
                        StandardOpenOption.CREATE, StandardOpenOption.APPEND)) {
                    do {
                        w.write(e.time() + "\t" + e.type() + "\t" + e.parkingId() + "\t" + e.username() + "\t" + e.message());
                        w.newLine();
                    } while ((e = toWrite.poll()) != null);
                }
            } catch (InterruptedException ex) {
                return;
            } catch (IOException ex) {
                Log.info("Écriture de l'historique impossible : " + ex.getMessage());
            }
        }
    }

    /** Entrées les plus récentes d'abord. type / parkingId vides = pas de filtre. */
    public synchronized List<HistoryEntry> query(String type, String parkingId, int limit) {
        List<HistoryEntry> out = new ArrayList<>();
        for (HistoryEntry e : entries) {
            if (out.size() >= limit) break;
            if (type != null && !type.isEmpty() && !type.equals(e.type())) continue;
            if (parkingId != null && !parkingId.isEmpty() && !parkingId.equals(e.parkingId())) continue;
            out.add(e);
        }
        return out;
    }

    public String toCsv() {
        StringBuilder sb = new StringBuilder("﻿Date;Type;Parking;Utilisateur;Message\r\n");
        for (HistoryEntry e : query(null, null, MAX_IN_MEMORY)) {
            sb.append(F.format(Instant.ofEpochMilli(e.time()).atZone(ZoneId.systemDefault()))).append(';')
              .append(csv(e.type())).append(';').append(csv(e.parkingId())).append(';')
              .append(csv(e.username())).append(';').append(csv(e.message())).append("\r\n");
        }
        return sb.toString();
    }

    public static String csv(String s) {
        if (s == null) return "";
        if (!s.isEmpty() && "=+-@".indexOf(s.charAt(0)) >= 0) s = "'" + s;   // anti-injection de formule
        if (s.matches("(?s).*[;\"\\r\\n].*")) return '"' + s.replace("\"", "\"\"") + '"';
        return s;
    }
}
