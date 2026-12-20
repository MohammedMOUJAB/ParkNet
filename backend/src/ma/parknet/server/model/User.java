package ma.parknet.server.model;

import java.io.Serializable;

/** Utilisateur vu par les clients. Le sel et le hash du mot de passe ne sortent jamais du serveur. */
public class User implements Serializable {
    private static final long serialVersionUID = 1L;

    private final String username;
    private final Role role;

    public User(String username, Role role) {
        this.username = username;
        this.role = role;
    }

    public String username() { return username; }
    public Role role() { return role; }
}
