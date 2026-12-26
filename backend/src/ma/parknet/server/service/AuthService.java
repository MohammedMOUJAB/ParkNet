package ma.parknet.server.service;

import ma.parknet.common.Config;
import ma.parknet.common.Log;
import ma.parknet.server.model.Role;
import ma.parknet.server.model.User;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * Comptes, sessions et rôles.
 * <ul>
 *   <li>Les comptes sont enregistrés dans le fichier {@code <data.dir>/users.tsv} (une ligne par compte :
 *       identifiant, rôle, sel, empreinte, séparés par une tabulation).</li>
 *   <li>Le mot de passe n'est jamais stocké : seule son empreinte PBKDF2-HMAC-SHA256 (avec un sel aléatoire
 *       par compte) l'est. Elle ne peut pas être « déchiffrée », on la recalcule à chaque connexion.</li>
 *   <li>Une session expire après session.timeout.minutes sans activité (réglable par l'administrateur).</li>
 *   <li>Concurrence (cours) : les deux tables sont des collections ordinaires protégées par le moniteur
 *       de l'objet AuthService (méthodes et blocs {@code synchronized}). Appelé par les threads REST et RMI.</li>
 * </ul>
 */
public class AuthService {

    // Caractères autorisés ; les longueurs min et max sont des réglages (SettingsService)
    private static final Pattern USERNAME_CHARS = Pattern.compile("[A-Za-z0-9._-]+");
    private static final int PBKDF2_ITERATIONS = 65_536;
    private static final int HASH_BITS = 256;
    private static final int SALT_BYTES = 16;
    private static final int TOKEN_BYTES = 24;
    private static final byte[] DUMMY_SALT = new byte[SALT_BYTES];

    /** Compte tel qu'il est enregistré. Seuls username et role sortent du service (classe User). */
    private static class Account {
        final String username;
        final Role role;
        final String salt;
        final String hash;

        Account(String username, Role role, String salt, String hash) {
            this.username = username;
            this.role = role;
            this.salt = salt;
            this.hash = hash;
        }
    }

    /**
     * Clé = identifiant en minuscules : « Sara » et « sara » désignent le même compte.
     * TreeMap : les comptes restent triés par identifiant (fichier et listUsers()).
     * Protégée par synchronized(this).
     */
    private Map<String, Account> accounts = new TreeMap<>();

    /** Session ouverte : compte concerné et instant de sa dernière utilisation (pour l'expiration). */
    private static class Session {
        final String accountKey;
        long lastUsed;   // protégé par synchronized(AuthService.this)

        Session(String accountKey, long lastUsed) {
            this.accountKey = accountKey;
            this.lastUsed = lastUsed;
        }
    }

    /** Jeton de session -> session. Protégée par synchronized(this). */
    private final Map<String, Session> tokens = new HashMap<>();

    private final SecureRandom random = new SecureRandom();
    private final Path file;
    private final SettingsService settings;   // expiration des sessions, longueurs : lus à chaque usage
    private volatile ReservationService reservations;   // pour annuler les réservations d'un compte supprimé

    public AuthService(Config config, SettingsService settings) throws IOException {
        this.settings = settings;
        Path dir = Path.of(config.str("data.dir", "data"));
        Files.createDirectories(dir);
        file = dir.resolve("users.tsv");
        load();
        if (accounts.isEmpty()) {
            Map<String, Account> seed = new TreeMap<>();
            seed.put("admin", newAccount("admin", "admin123", Role.ADMIN));
            seed.put("user", newAccount("user", "user123", Role.USER));
            try {
                commit(seed);
            } catch (ServiceException e) {
                throw new IOException(e.getMessage(), e);
            }
            Log.info("Aucun compte trouvé : comptes par défaut créés (admin, user) dans " + file);
        }
    }

    /** Appelée par CentralServer au démarrage : ReservationService est créé après AuthService. */
    public void bind(ReservationService reservations) {
        this.reservations = reservations;
    }

    // ================================================================ sessions

    /** @return le jeton de session. Même message d'erreur pour un identifiant inconnu et un mauvais mot de passe. */
    public String login(String username, String password) throws ServiceException {
        Account a;
        synchronized (this) {
            a = username == null ? null : accounts.get(key(username));
        }
        // Le calcul PBKDF2 est volontairement lent : il est fait HORS du verrou,
        // pour ne pas bloquer les autres threads pendant ce temps.
        String expected = a != null ? a.hash : "";
        String actual = hash(password == null ? "" : password, a != null ? decode(a.salt) : DUMMY_SALT);
        if (a == null || password == null || !MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), actual.getBytes(StandardCharsets.UTF_8))) {
            throw new ServiceException(401, "Identifiant ou mot de passe incorrect");
        }
        byte[] raw = new byte[TOKEN_BYTES];
        random.nextBytes(raw);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
        synchronized (this) {
            long now = System.currentTimeMillis();
            purgeExpiredSessions(now);   // à chaque connexion : la table ne grossit pas indéfiniment
            tokens.put(token, new Session(key(a.username), now));
        }
        return token;
    }

    public synchronized void logout(String token) {
        if (token != null) tokens.remove(token);
    }

    /** Vérifie le jeton et prolonge la session : l'expiration compte à partir de la dernière activité. */
    public synchronized User requireUser(String token) throws ServiceException {
        Session s = token == null ? null : tokens.get(token);
        long now = System.currentTimeMillis();
        if (s != null && now - s.lastUsed > sessionTimeoutMs()) {
            tokens.remove(token);
            s = null;
        }
        Account a = s == null ? null : accounts.get(s.accountKey);
        if (a == null) throw new ServiceException(401, "Session expirée, reconnectez-vous");
        s.lastUsed = now;
        return toUser(a);
    }

    private long sessionTimeoutMs() {
        return settings.get(SettingsService.SESSION_TIMEOUT_MINUTES) * 60_000L;
    }

    /** Appelée sous le verrou. */
    private void purgeExpiredSessions(long now) {
        long timeout = sessionTimeoutMs();
        Iterator<Session> it = tokens.values().iterator();
        while (it.hasNext()) {
            if (now - it.next().lastUsed > timeout) it.remove();
        }
    }

    public User requireAdmin(String token) throws ServiceException {
        User u = requireUser(token);
        if (u.role() != Role.ADMIN) throw new ServiceException(403, "Accès réservé aux administrateurs");
        return u;
    }

    // ================================================================ gestion des comptes

    public void createUser(String username, String password, Role role) throws ServiceException {
        int userMin = settings.get(SettingsService.USERNAME_MIN);
        int userMax = settings.get(SettingsService.USERNAME_MAX);
        if (username == null || username.length() < userMin || username.length() > userMax
                || !USERNAME_CHARS.matcher(username).matches()) {
            throw new ServiceException(400, "Identifiant : " + userMin + " à " + userMax
                    + " caractères (lettres, chiffres, point, tiret, souligné)");
        }
        int passMin = settings.get(SettingsService.PASSWORD_MIN);
        int passMax = settings.get(SettingsService.PASSWORD_MAX);
        if (password == null || password.length() < passMin || password.length() > passMax) {
            throw new ServiceException(400, "Le mot de passe doit contenir de " + passMin + " à " + passMax + " caractères");
        }
        // Calcul PBKDF2 (lent) HORS du verrou, comme dans login() : les autres threads ne l'attendent pas
        Account account = newAccount(username, password, role);
        synchronized (this) {
            // La vérification d'unicité et l'enregistrement restent ensemble sous le verrou
            if (accounts.containsKey(key(username))) throw new ServiceException(409, "Cet identifiant existe déjà");
            Map<String, Account> next = new TreeMap<>(accounts);
            next.put(key(username), account);
            commit(next);
        }
        Log.info("Compte créé : " + username + " (" + role + ")");
    }

    /** Supprime le compte, coupe ses sessions, puis annule ses réservations actives. */
    public void deleteUser(String username) throws ServiceException {
        Account a;
        synchronized (this) {
            a = find(username);
            if (a.role == Role.ADMIN && adminCount() == 1) {
                throw new ServiceException(409, "Impossible de supprimer le dernier administrateur");
            }
            String k = key(username);
            Map<String, Account> next = new TreeMap<>(accounts);
            next.remove(k);
            commit(next);

            Iterator<Session> it = tokens.values().iterator();
            while (it.hasNext()) {
                if (it.next().accountKey.equals(k)) it.remove();
            }
        }
        // Hors du verrou : l'annulation attend la réponse de l'agent (règle 3 du README, partie 6)
        reservations.cancelAllOf(a.username);
    }

    public synchronized void setUserRole(String username, Role role) throws ServiceException {
        Account a = find(username);
        if (a.role == Role.ADMIN && role != Role.ADMIN && adminCount() == 1) {
            throw new ServiceException(409, "Impossible de retirer le rôle du dernier administrateur");
        }
        Map<String, Account> next = new TreeMap<>(accounts);
        next.put(key(username), new Account(a.username, role, a.salt, a.hash));
        commit(next);
    }

    /** Comptes triés par identifiant (ordre de la TreeMap). */
    public synchronized List<User> listUsers() {
        List<User> out = new ArrayList<>();
        for (Account a : accounts.values()) out.add(toUser(a));
        return out;
    }

    // ================================================================ utilitaires

    /** Appelée sous le verrou (méthodes synchronized). */
    private Account find(String username) throws ServiceException {
        Account a = username == null ? null : accounts.get(key(username));
        if (a == null) throw new ServiceException(404, "Utilisateur introuvable");
        return a;
    }

    /** Appelée sous le verrou (méthodes synchronized). */
    private int adminCount() {
        int n = 0;
        for (Account a : accounts.values()) {
            if (a.role == Role.ADMIN) n++;
        }
        return n;
    }

    private static String key(String username) {
        return username.trim().toLowerCase(Locale.ROOT);
    }

    private static User toUser(Account a) {
        return new User(a.username, a.role);
    }

    private Account newAccount(String username, String password, Role role) {
        byte[] salt = new byte[SALT_BYTES];
        random.nextBytes(salt);
        return new Account(username, role, Base64.getEncoder().encodeToString(salt), hash(password, salt));
    }

    private static byte[] decode(String base64) {
        return Base64.getDecoder().decode(base64);
    }

    private static String hash(String password, byte[] salt) {
        try {
            PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, PBKDF2_ITERATIONS, HASH_BITS);
            return Base64.getEncoder().encodeToString(
                    SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("PBKDF2 indisponible", e);
        }
    }

    // ================================================================ fichier users.tsv

    private synchronized void load() throws IOException {
        if (!Files.exists(file)) return;
        Map<String, Account> loaded = new TreeMap<>();
        int lineNo = 0;
        for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
            lineNo++;
            if (line.trim().isEmpty()) continue;
            String[] c = line.split("\t");
            try {
                if (c.length != 4) throw new IllegalArgumentException("4 colonnes attendues");
                loaded.put(key(c[0]), new Account(c[0], Role.valueOf(c[1]), c[2], c[3]));
            } catch (IllegalArgumentException e) {
                Log.info("users.tsv ligne " + lineNo + " ignorée : " + e.getMessage());
            }
        }
        accounts = loaded;
    }

    /**
     * Écrit d'abord le fichier, puis seulement remplace la table en mémoire :
     * une erreur disque ne laisse pas de compte fantôme. Appelée sous le verrou.
     */
    private synchronized void commit(Map<String, Account> next) throws ServiceException {
        write(next);
        accounts = next;
    }

    private void write(Map<String, Account> state) throws ServiceException {
        List<String> lines = new ArrayList<>();
        for (Account a : state.values()) lines.add(String.join("\t", a.username, a.role.name(), a.salt, a.hash));
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        try {
            Files.write(tmp, lines, StandardCharsets.UTF_8);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            Log.info("Écriture de " + file + " impossible : " + e);
            throw new ServiceException(500, "Enregistrement des comptes impossible");
        }
    }
}
