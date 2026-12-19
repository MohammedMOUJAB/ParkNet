package ma.parknet.server.service;

import ma.parknet.server.model.User;
import ma.parknet.server.model.User.Role;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** Authentification par jeton + rôles. Mots de passe hachés en PBKDF2. */
public class AuthService {
    private final Map<String, User> users = new ConcurrentHashMap<>();
    private final Map<String, String> tokens = new ConcurrentHashMap<>();   // jeton -> nom d'utilisateur
    private final SecureRandom random = new SecureRandom();
    private final Path file;

    public AuthService(Path dataDir) throws IOException {
        Files.createDirectories(dataDir);
        file = dataDir.resolve("users.tsv");
        if (Files.exists(file)) {
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                String[] c = line.split("\t");
                if (c.length == 4) users.put(c[0], new User(c[0], Role.valueOf(c[1]), c[2], c[3]));
            }
        }
        if (users.isEmpty()) {
            users.put("admin", make("admin", "admin123", Role.ADMIN));
            users.put("user", make("user", "user123", Role.USER));
            save();
        }
    }

    private User make(String username, String password, Role role) {
        byte[] salt = new byte[16];
        random.nextBytes(salt);
        return new User(username, role, Base64.getEncoder().encodeToString(salt), hash(password, salt));
    }

    private static String hash(String password, byte[] salt) {
        try {
            PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, 65_536, 256);
            return Base64.getEncoder().encodeToString(
                    SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private synchronized void save() {
        List<String> lines = new ArrayList<>();
        for (User u : users.values()) lines.add(u.username() + "\t" + u.role() + "\t" + u.salt() + "\t" + u.hash());
        try {
            Files.write(file, lines, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("Sauvegarde des utilisateurs impossible", e);
        }
    }

    /** @return le jeton de session */
    public String login(String username, String password) throws ServiceException {
        User u = username == null ? null : users.get(username);
        if (u == null || password == null
                || !MessageDigest.isEqual(hash(password, Base64.getDecoder().decode(u.salt())).getBytes(), u.hash().getBytes())) {
            throw new ServiceException(401, "Identifiant ou mot de passe incorrect");
        }
        byte[] b = new byte[24];
        random.nextBytes(b);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(b);
        tokens.put(token, username);
        return token;
    }

    public void logout(String token) { if (token != null) tokens.remove(token); }

    public User require(String token) throws ServiceException {
        String name = token == null ? null : tokens.get(token);
        User u = name == null ? null : users.get(name);
        if (u == null) throw new ServiceException(401, "Session expirée, reconnectez-vous");
        return u;
    }

    public User requireAdmin(String token) throws ServiceException {
        User u = require(token);
        if (u.role() != Role.ADMIN) throw new ServiceException(403, "Accès réservé aux administrateurs");
        return u;
    }

    public synchronized User create(String username, String password, Role role) throws ServiceException {
        if (username == null || !username.matches("[A-Za-z0-9._-]{3,30}"))
            throw new ServiceException(400, "Identifiant : 3 à 30 caractères (lettres, chiffres, . _ -)");
        if (password == null || password.length() < 6)
            throw new ServiceException(400, "Le mot de passe doit contenir au moins 6 caractères");
        if (users.containsKey(username)) throw new ServiceException(409, "Cet identifiant existe déjà");
        User u = make(username, password, role);
        users.put(username, u);
        save();
        return u;
    }

    public synchronized void setRole(String username, Role role, String by) throws ServiceException {
        User u = users.get(username);
        if (u == null) throw new ServiceException(404, "Utilisateur introuvable");
        if (username.equals(by)) throw new ServiceException(409, "Vous ne pouvez pas modifier votre propre rôle");
        users.put(username, new User(username, role, u.salt(), u.hash()));
        save();
    }

    public synchronized void delete(String username, String by) throws ServiceException {
        if (username.equals(by)) throw new ServiceException(409, "Vous ne pouvez pas supprimer votre propre compte");
        if (users.remove(username) == null) throw new ServiceException(404, "Utilisateur introuvable");
        tokens.values().removeIf(username::equals);
        save();
    }

    public List<User> list() {
        List<User> out = new ArrayList<>(users.values());
        out.sort(Comparator.comparing(User::username));
        return out;
    }
}
