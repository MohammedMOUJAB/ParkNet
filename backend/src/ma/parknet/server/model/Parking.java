package ma.parknet.server.model;

/** État d'un parking connu du serveur. Les champs mutables sont protégés par le moniteur de l'objet. */
public class Parking {
    public final String id;
    private String name, city, address;
    private int total;
    private String places;          // dernier état reçu par UDP
    private long lastSeen;
    private long lastSeq;
    private String session;
    private boolean online;
    private Integer threshold;      // seuil d'alerte propre à ce parking (null = seuil global)
    private boolean alerting;

    public Parking(String id) { this.id = id; }

    public synchronized void register(String name, String city, String address, int total, String session) {
        this.name = name;
        this.city = city;
        this.address = address;
        if (places == null || places.length() != total) places = "F".repeat(total);
        this.total = total;
        this.session = session;
        this.lastSeq = 0;
        this.lastSeen = System.currentTimeMillis();
    }

    /** Applique un datagramme. Refuse les paquets d'une ancienne session ou arrivés dans le désordre. */
    public synchronized boolean update(String session, long seq, String places) {
        if (session == null || !session.equals(this.session) || seq <= lastSeq) return false;
        if (places == null || places.length() != total || !places.matches("[FORU]+")) return false;
        this.lastSeq = seq;
        this.places = places;
        this.lastSeen = System.currentTimeMillis();
        return true;
    }

    /** @return true si l'agent vient de passer en ligne */
    public synchronized boolean markOnline() {
        if (online) return false;
        online = true;
        return true;
    }

    /** @return true si l'agent vient d'être déclaré inactif */
    public synchronized boolean markOfflineIfSilent(long timeoutMs) {
        if (!online || System.currentTimeMillis() - lastSeen < timeoutMs) return false;
        online = false;
        return true;
    }

    public synchronized String getName() { return name; }
    public synchronized String getCity() { return city; }
    public synchronized String getAddress() { return address; }
    public synchronized int getTotal() { return total; }
    public synchronized String getPlaces() { return places; }
    public synchronized long getLastSeen() { return lastSeen; }
    public synchronized boolean isOnline() { return online; }
    public synchronized Integer getThreshold() { return threshold; }
    public synchronized void setThreshold(Integer t) { threshold = t; }
    public synchronized boolean isAlerting() { return alerting; }
    public synchronized void setAlerting(boolean a) { alerting = a; }
}
