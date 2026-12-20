package ma.parknet.server.service;

import ma.parknet.common.Config;
import ma.parknet.common.Log;
import ma.parknet.server.model.HistoryType;
import ma.parknet.server.model.Setting;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

/**
 * Réglages du serveur (durées, seuils, limites) modifiables par l'administrateur sans redémarrage.
 * Valeur retenue, par priorité croissante : valeur du code, puis server.properties (valeur par défaut),
 * puis data/settings.properties (valeurs modifiées par l'administrateur, conservées après un redémarrage).
 * Lu par tous les threads (REST, RMI, TCP, UDP, watchdog) : tout l'état est protégé par synchronized(this).
 */
public class SettingsService {

    // Clés, identiques à celles de server.properties. Personne n'écrit ces chaînes en dur ailleurs.
    public static final String ALERT_THRESHOLD = "alert.threshold";
    public static final String ALERT_MARGIN = "alert.margin.points";
    public static final String AGENT_TIMEOUT_SECONDS = "agent.timeout.seconds";
    public static final String RESERVATION_EXPIRE_MINUTES = "reservation.expire.minutes";
    public static final String SESSION_TIMEOUT_MINUTES = "session.timeout.minutes";
    public static final String RESERVATION_KEEP_HOURS = "reservation.keep.hours";
    public static final String PASSWORD_MIN = "password.min.length";
    public static final String PASSWORD_MAX = "password.max.length";
    public static final String USERNAME_MIN = "username.min.length";
    public static final String USERNAME_MAX = "username.max.length";
    public static final String PLATE_MAX = "plate.max.length";
    public static final String PARKING_MAX_PLACES = "parking.max.places";
    public static final String HISTORY_MEMORY_MAX = "history.memory.max";
    public static final String HISTORY_RMI_MAX = "history.rmi.max";
    public static final String ALERTS_MEMORY_MAX = "alerts.memory.max";
    public static final String WATCHDOG_PERIOD_MS = "watchdog.period.ms";
    public static final String AGENT_ACK_TIMEOUT_MS = "agent.ack.timeout.ms";
    public static final String AGENT_REGISTER_TIMEOUT_SECONDS = "agent.register.timeout.seconds";

    private static final String PARKING_PREFIX = "parking.";
    private static final String PARKING_SUFFIX = ".alert.threshold";

    /** Définition fixe d'un réglage : ce qui ne change pas quand l'administrateur modifie la valeur. */
    private static class Def {
        final String key, description, unit;
        final int codeDefault, min, max;
        final boolean advanced;

        Def(String key, String description, String unit, int codeDefault, int min, int max, boolean advanced) {
            this.key = key;
            this.description = description;
            this.unit = unit;
            this.codeDefault = codeDefault;
            this.min = min;
            this.max = max;
            this.advanced = advanced;
        }
    }

    // Définitions, dans l'ordre d'affichage. Remplie une fois dans le constructeur, puis seulement lue.
    private final Map<String, Def> defs = new LinkedHashMap<>();

    // État protégé par synchronized(this)
    private final Map<String, Integer> defaults = new HashMap<>();          // valeur de server.properties
    private Map<String, Integer> values = new HashMap<>();                  // valeur actuelle
    private Map<String, Integer> parkingThresholds = new HashMap<>();       // seuil propre à un parking

    private final Path file;
    private volatile HistoryService history;   // branché après coup : HistoryService lit aussi ses réglages ici

    public SettingsService(Config config) throws IOException {
        define(ALERT_THRESHOLD, "Taux d'occupation à partir duquel une alerte est déclenchée", "%", 85, 1, 100, false);
        define(ALERT_MARGIN, "L'alerte retombe sous « seuil − marge » (évite les alertes en rafale)", "points", 3, 0, 20, false);
        define(AGENT_TIMEOUT_SECONDS, "Sans message pendant ce délai, le parking passe INACTIF", "s", 10, 3, 300, false);
        define(RESERVATION_EXPIRE_MINUTES, "Sans arrivée dans ce délai, la réservation expire et la place est libérée", "min", 15, 1, 1440, false);
        define(SESSION_TIMEOUT_MINUTES, "Sans activité pendant ce délai, l'utilisateur doit se reconnecter", "min", 120, 5, 1440, false);
        define(RESERVATION_KEEP_HOURS, "Délai avant qu'une réservation terminée disparaisse de la liste (elle reste dans l'historique)", "h", 24, 1, 720, false);
        define(PASSWORD_MIN, "Nombre minimal de caractères d'un mot de passe", "caractères", 6, 4, 200, false);
        define(PASSWORD_MAX, "Nombre maximal de caractères d'un mot de passe", "caractères", 100, 4, 200, false);
        define(USERNAME_MIN, "Nombre minimal de caractères d'un identifiant", "caractères", 3, 1, 50, false);
        define(USERNAME_MAX, "Nombre maximal de caractères d'un identifiant", "caractères", 30, 1, 50, false);
        define(PLATE_MAX, "Nombre maximal de caractères d'une immatriculation", "caractères", 30, 5, 50, false);
        define(PARKING_MAX_PLACES, "Nombre maximal de places qu'un agent peut déclarer", "places", 5000, 1, 100000, false);
        define(HISTORY_MEMORY_MAX, "Nombre de lignes d'historique affichables (le fichier garde tout)", "lignes", 10000, 100, 100000, false);
        define(HISTORY_RMI_MAX, "Nombre maximal de lignes d'historique renvoyées au client Java (RMI)", "lignes", 1000, 10, 10000, false);
        define(ALERTS_MEMORY_MAX, "Nombre d'alertes conservées et affichables", "alertes", 200, 10, 5000, false);
        define(WATCHDOG_PERIOD_MS, "Fréquence des vérifications du serveur (expirations, agents inactifs, seuils)", "ms", 1000, 200, 10000, true);
        define(AGENT_ACK_TIMEOUT_MS, "Attente maximale de la confirmation d'un agent ; au-delà, erreur 503", "ms", 3000, 500, 30000, true);
        define(AGENT_REGISTER_TIMEOUT_SECONDS, "Temps laissé à un agent qui vient de se connecter pour s'identifier", "s", 10, 1, 60, true);

        // 1. Valeurs par défaut : celles de server.properties, sinon celles du code
        for (Def d : defs.values()) {
            int v = d.codeDefault;
            try {
                v = config.integer(d.key, d.codeDefault);
            } catch (NumberFormatException e) {
                Log.info("server.properties : " + d.key + " n'est pas un nombre entier, valeur " + d.codeDefault + " utilisée");
            }
            if (v < d.min || v > d.max) {
                Log.info("server.properties : " + d.key + " = " + v + " hors bornes [" + d.min + " ; " + d.max
                        + "], valeur " + d.codeDefault + " utilisée");
                v = d.codeDefault;
            }
            defaults.put(d.key, v);
        }
        values = new HashMap<>(defaults);

        // 2. Valeurs modifiées par l'administrateur lors d'une exécution précédente
        Path dir = Path.of(config.str("data.dir", "data"));
        Files.createDirectories(dir);
        file = dir.resolve("settings.properties");
        load();

        String error = checkConstraints(values, parkingThresholds);
        if (error != null) {
            Log.info("Réglages incohérents (" + error + ") : valeurs par défaut utilisées");
            values = new HashMap<>(defaults);
            parkingThresholds = new HashMap<>();
        }
    }

    /** Branche l'historique, créé après ce service (il lit lui-même ses réglages ici). */
    public void bind(HistoryService history) {
        this.history = history;
    }

    private void define(String key, String description, String unit, int codeDefault, int min, int max, boolean advanced) {
        defs.put(key, new Def(key, description, unit, codeDefault, min, max, advanced));
    }

    // ================================================================ lecture

    /** Valeur actuelle d'un réglage. Appelée par tous les services au moment où ils s'en servent. */
    public synchronized int get(String key) {
        Integer v = values.get(key);
        if (v == null) throw new IllegalArgumentException("Réglage inconnu : " + key);
        return v;
    }

    /** Tous les réglages, dans l'ordre d'affichage, avec leur valeur actuelle et leurs bornes. */
    public synchronized List<Setting> listSettings() {
        List<Setting> out = new ArrayList<>();
        for (Def d : defs.values()) out.add(toSetting(d));
        return out;
    }

    /** Seuil propre à un parking, ou null s'il suit le seuil global. */
    public synchronized Integer getParkingThreshold(String parkingId) {
        return parkingThresholds.get(parkingId);
    }

    // ================================================================ modification (administrateur)

    /** Modifie un réglage. 404 si la clé est inconnue, 400 si la valeur est hors bornes ou incohérente. */
    public Setting setSetting(String key, int value, String adminUsername) throws ServiceException {
        Def d = defs.get(key);
        if (d == null) throw new ServiceException(404, "Réglage inconnu : " + key);
        if (value < d.min || value > d.max) {
            throw new ServiceException(400, d.description + " : la valeur doit être comprise entre "
                    + d.min + " et " + d.max + " " + d.unit);
        }
        synchronized (this) {
            int old = values.get(key);
            Map<String, Integer> next = new HashMap<>(values);
            next.put(key, value);
            String error = checkConstraints(next, parkingThresholds);
            if (error != null) throw new ServiceException(400, error);
            save(next, parkingThresholds);   // le fichier d'abord : une erreur disque ne change rien en mémoire
            values = next;
            // Historique sous le verrou : deux modifications simultanées sont journalisées dans l'ordre.
            // Sans interblocage : HistoryService ne tient jamais son verrou en appelant ce service.
            if (old != value) {
                addHistory(ALERT_THRESHOLD.equals(key) ? HistoryType.SEUIL_MODIFIE : HistoryType.PARAMETRE_MODIFIE,
                        "", adminUsername, ALERT_THRESHOLD.equals(key)
                                ? "Seuil global fixé à " + value + " %"
                                : "Réglage " + key + " : " + old + " → " + value + " " + d.unit);
            }
            return toSetting(d);
        }
    }

    /**
     * Fixe le seuil propre à un parking (1 à 100 %), ou le retire avec null : le parking suit alors le seuil global.
     * L'existence du parking est vérifiée par ParkingService avant l'appel.
     */
    public void setParkingThreshold(String parkingId, Integer value, String adminUsername) throws ServiceException {
        if (value != null && (value < 1 || value > 100)) {
            throw new ServiceException(400, "Le seuil d'un parking doit être compris entre 1 et 100 %");
        }
        synchronized (this) {
            Map<String, Integer> next = new HashMap<>(parkingThresholds);
            if (value == null) next.remove(parkingId);
            else next.put(parkingId, value);
            String error = checkConstraints(values, next);
            if (error != null) throw new ServiceException(400, error);
            save(values, next);
            parkingThresholds = next;
            addHistory(HistoryType.SEUIL_MODIFIE, parkingId, adminUsername, value == null
                    ? "Seuil propre retiré : le parking suit le seuil global"
                    : "Seuil du parking fixé à " + value + " %");
        }
    }

    // ================================================================ utilitaires

    private Setting toSetting(Def d) {
        return new Setting(d.key, d.description, d.unit, values.get(d.key), defaults.get(d.key), d.min, d.max, d.advanced);
    }

    private void addHistory(HistoryType type, String parkingId, String adminUsername, String message) {
        HistoryService h = history;
        if (h != null) h.addEntry(type, parkingId, adminUsername, message);
    }

    /** Règles entre réglages. @return le message d'erreur à afficher, ou null si tout est cohérent. */
    private static String checkConstraints(Map<String, Integer> v, Map<String, Integer> parkings) {
        int margin = v.get(ALERT_MARGIN);
        if (margin >= v.get(ALERT_THRESHOLD)) {
            return "La marge de levée de l'alerte (" + margin + " points) doit rester inférieure au seuil global ("
                    + v.get(ALERT_THRESHOLD) + " %)";
        }
        for (Map.Entry<String, Integer> e : parkings.entrySet()) {
            if (margin >= e.getValue()) {
                return "La marge de levée de l'alerte (" + margin + " points) doit rester inférieure au seuil du parking "
                        + e.getKey() + " (" + e.getValue() + " %)";
            }
        }
        if (v.get(PASSWORD_MIN) > v.get(PASSWORD_MAX)) {
            return "La longueur minimale du mot de passe ne peut pas dépasser la longueur maximale";
        }
        if (v.get(USERNAME_MIN) > v.get(USERNAME_MAX)) {
            return "La longueur minimale de l'identifiant ne peut pas dépasser la longueur maximale";
        }
        if (v.get(AGENT_TIMEOUT_SECONDS) * 1000L <= v.get(WATCHDOG_PERIOD_MS)) {
            return "Le délai d'inactivité d'un agent doit rester supérieur à la période de surveillance";
        }
        return null;
    }

    /** Relit data/settings.properties. Une valeur illisible ou hors bornes est ignorée (journalisée). */
    private void load() throws IOException {
        if (!Files.exists(file)) return;
        Properties p = new Properties();
        try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            p.load(r);
        }
        for (String name : p.stringPropertyNames()) {
            try {
                int v = Integer.parseInt(p.getProperty(name).trim());
                if (name.startsWith(PARKING_PREFIX) && name.endsWith(PARKING_SUFFIX)) {
                    String parkingId = name.substring(PARKING_PREFIX.length(), name.length() - PARKING_SUFFIX.length());
                    if (v < 1 || v > 100) throw new IllegalArgumentException("hors bornes");
                    parkingThresholds.put(parkingId, v);
                } else {
                    Def d = defs.get(name);
                    if (d == null) throw new IllegalArgumentException("réglage inconnu");
                    if (v < d.min || v > d.max) throw new IllegalArgumentException("hors bornes");
                    values.put(name, v);
                }
            } catch (IllegalArgumentException e) {
                Log.info(file + " : " + name + " ignoré (" + e.getMessage() + ")");
            }
        }
    }

    /**
     * N'enregistre que ce que l'administrateur a changé : une valeur égale à celle de server.properties
     * n'est pas écrite, pour qu'une modification ultérieure de server.properties reste prise en compte.
     */
    private void save(Map<String, Integer> v, Map<String, Integer> parkings) throws ServiceException {
        Properties p = new Properties();
        for (Map.Entry<String, Integer> e : v.entrySet()) {
            if (!e.getValue().equals(defaults.get(e.getKey()))) p.setProperty(e.getKey(), String.valueOf(e.getValue()));
        }
        for (Map.Entry<String, Integer> e : parkings.entrySet()) {
            p.setProperty(PARKING_PREFIX + e.getKey() + PARKING_SUFFIX, String.valueOf(e.getValue()));
        }
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        try {
            try (Writer w = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
                p.store(w, "Réglages modifiés par l'administrateur (prioritaires sur server.properties)");
            }
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            Log.info("Écriture de " + file + " impossible : " + e);
            throw new ServiceException(500, "Enregistrement des réglages impossible");
        }
    }
}
