package ma.parknet.common;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.Properties;

/** Lecture d'un fichier .properties (UTF-8). */
public final class Config {
    private final Properties p = new Properties();

    public Config(String path) throws IOException {
        try (Reader r = Files.newBufferedReader(Path.of(path), StandardCharsets.UTF_8)) {
            p.load(r);
        }
    }

    public String str(String key, String def) { return p.getProperty(key, def).trim(); }
    public int integer(String key, int def) { return Integer.parseInt(str(key, String.valueOf(def))); }
    public double decimal(String key, double def) { return Double.parseDouble(str(key, String.valueOf(def))); }
}
