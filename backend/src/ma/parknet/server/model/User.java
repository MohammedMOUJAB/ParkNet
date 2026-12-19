package ma.parknet.server.model;

/** Compte utilisateur (mot de passe stocké haché avec sel). */
public record User(String username, Role role, String salt, String hash) {
    public enum Role { ADMIN, USER }
}
