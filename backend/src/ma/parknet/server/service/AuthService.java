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
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Comptes, sessions et rôles.
 * <ul>
 *   <li>Les comptes sont enregistrés dans le fichier {@code <data.dir>/users.tsv} (une ligne par compte :
 *       identifiant, rôle, sel, empreinte, séparés par une tabulation).</li>
 *   <li>Le mot de passe n'est jamais stocké : seule son empreinte PBKDF2-HMAC-SHA256 (avec un sel aléatoire
 *       par compte) l'est. Elle ne peut pas être « déchiffrée », on la recalcule à chaque connexion.</li>
 *   <li>Thread-safety : la table des comptes est un instantané immuable remplacé en bloc (lectures sans verrou) ;
 *       toutes les modifications sont {@code synchronized}.</li>
 * </ul>
 */
public class AuthService {

    private static final Pattern USERNAME = Pattern.compile("[A-Za-z0-9._-]{3,30}");
    private static final int PASSWORD_MIN = 6;
    private static final int PASSWORD_MAX = 100;
    private static final int PBKDF2_ITERATIONS = 65_536;
    private static final int HASH_BITS = 256;
    private static final int SALT_BYTES = 16;
    private static final int TOKEN_BYTES = 24;
    private static final byte[] DUMMY_SALT = new byte[SALT_BYTES];

    /** Compte tel qu'il est enregistré. Seuls {@code username} et {@code role} sortent du service (classe User). */
    private record Account(String username, Role role, String salt, String hash) { }

    /** Clé = identifiant en minuscules : « Sara » et « sara » désignent le même compte. */
    private volatile Map<String, Account> accounts = Map.of();
    private final Map<String, String> tokens = new ConcurrentHashMap<>();   // jeton -> clé du compte
    private final SecureRandom random = new SecureRandom();
    private final Path file;

    public AuthService(Config config) throws IOException {
        Path dir = Path.of(config.str("data.dir", "data"));
        Files.createDirectories(dir);
        file = dir.resolve("users.tsv");
        load();
        if (accounts.isEmpty()) {
            Map<String, Account> seed = new TreeMap<>();
            seed.put("admin", newAccount("admin", "admin123", Role.ADMIN));
            seed.put("user", newAccount("user", "user123", Role.USER));
            accounts = Map.copyOf(seed);
            try {
                write(seed);
            } catch (ServiceException e) {
                throw new IOException(e.getMessage(), e);
            }
            Log.info("Aucun compte trouvé : comptes par défaut créés (admin, user) dans " + file);
        }
    }

    // ================================================================ sessions

    /** @return le jeton de session. Même message d'erreur pour un identifiant inconnu et un mauvais mot de passe. */
    public String login(String username, String password) throws ServiceException {
        Account a = username == null ? null : accounts.get(key(username));
        String expected = a != null ? a.hash : "";
        String actual = hash(password == null ? "" : password, a != null ? decode(a.salt) : DUMMY_SALT);
        if (a == null || password == null || !MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), actual.getBytes(StandardCharsets.UTF_8))) {
            throw new ServiceException(401, "Identifiant ou mot de passe incorrect");
        }
        byte[] raw = new byte[TOKEN_BYTES];
        random.nextBytes(raw);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
        tokens.put(token, key(a.username));
        return token;
    }

    public void logout(String token) {
        if (token != null) tokens.remove(token);
    }

    public User requireUser(String token) throws ServiceException {
        String k = token == null ? null : tokens.get(token);
        Account a = k == null ? null : accounts.get(k);
        if (a == null) throw new ServiceException(401, "Session expirée, reconnectez-vous");
        return toUser(a);
    }

    public User requireAdmin(String token) throws ServiceException {
        User u = requireUser(token);
        if (u.role() != Role.ADMIN) throw new ServiceException(403, "Accès réservé aux administrateurs");
        return u;
    }

    // ================================================================ gestion des comptes

    public synchronized void createUser(String username, String password, Role role) throws ServiceException {
        if (username == null || !USERNAME.matcher(username).matches()) {
            throw new ServiceException(400, "Identifiant : 3 à 30 caractères (lettres, chiffres, point, tiret, souligné)");
        }
        if (password == null || password.length() < PASSWORD_MIN || password.length() > PASSWORD_MAX) {
            throw new ServiceException(400, "Le mot de passe doit contenir de " + PASSWORD_MIN + " à " + PASSWORD_MAX + " caractères");
        }
        if (accounts.containsKey(key(username))) throw new ServiceException(409, "Cet identifiant existe déjà");
        Map<String, Account> next = new TreeMap<>(accounts);
        next.put(key(username), newAccount(username, password, role));
        commit(next);
        Log.info("Compte créé : " + username + " (" + role + ")");
    }

    public synchronized void deleteUser(String username) throws ServiceException {
        Account a = find(username);
        if (a.role == Role.ADMIN && adminCount() == 1) {
            throw new ServiceException(409, "Impossible de supprimer le dernier administrateur");
        }
        Map<String, Account> next = new TreeMap<>(accounts);
        next.remove(key(username));
        commit(next);
        tokens.values().removeIf(key(username)::equals);   // ses sessions ouvertes sont coupées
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

    public List<User> listUsers() {
        List<User> out = new ArrayList<>();
        for (Account a : accounts.values()) out.add(toUser(a));
        out.sort(Comparator.comparing(u -> u.username().toLowerCase(Locale.ROOT)));
        return out;
    }

    // ================================================================ utilitaires

    private Account find(String username) throws ServiceException {
        Account a = username == null ? null : accounts.get(key(username));
        if (a == null) throw new ServiceException(404, "Utilisateur introuvable");
        return a;
    }

    private long adminCount() {
        return accounts.values().stream().filter(a -> a.role == Role.ADMIN).count();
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

    private void load() throws IOException {
        if (!Files.exists(file)) return;
        Map<String, Account> loaded = new TreeMap<>();
        int lineNo = 0;
        for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
            lineNo++;
            if (line.isBlank()) continue;
            String[] c = line.split("\t");
            try {
                if (c.length != 4) throw new IllegalArgumentException("4 colonnes attendues");
                loaded.put(key(c[0]), new Account(c[0], Role.valueOf(c[1]), c[2], c[3]));
            } catch (IllegalArgumentException e) {
                Log.info("users.tsv ligne " + lineNo + " ignorée : " + e.getMessage());
            }
        }
        accounts = Map.copyOf(loaded);
    }

    /** Écrit d'abord le fichier, puis seulement publie le nouvel état : une erreur disque ne laisse pas de compte fantôme. */
    private void commit(Map<String, Account> next) throws ServiceException {
        write(next);
        accounts = Map.copyOf(next);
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
