package ma.parknet.server.model;

import java.io.Serializable;

/** Vue d'un parking envoyée aux clients (REST et RMI). Champs du README, partie 5.3. */
public class ParkingInfo implements Serializable {
    private static final long serialVersionUID = 1L;

    private final String parkingId;
    private final String name;
    private final String city;
    private final String address;
    private final int totalPlaces;
    private final int occupiedPlaces;
    private final int availablePlaces;
    private final int reservedPlaces;
    private final double occupancyRate;   // 0 à 100
    private final ParkingStatus status;
    private final int threshold;
    private final long lastSeen;          // millisecondes depuis 1970
    private final String places;          // une lettre F/O/R/U par place

    public ParkingInfo(String parkingId, String name, String city, String address,
                       int totalPlaces, int occupiedPlaces, int availablePlaces, int reservedPlaces,
                       double occupancyRate, ParkingStatus status, int threshold, long lastSeen, String places) {
        this.parkingId = parkingId;
        this.name = name;
        this.city = city;
        this.address = address;
        this.totalPlaces = totalPlaces;
        this.occupiedPlaces = occupiedPlaces;
        this.availablePlaces = availablePlaces;
        this.reservedPlaces = reservedPlaces;
        this.occupancyRate = occupancyRate;
        this.status = status;
        this.threshold = threshold;
        this.lastSeen = lastSeen;
        this.places = places;
    }

    public String parkingId() { return parkingId; }
    public String name() { return name; }
    public String city() { return city; }
    public String address() { return address; }
    public int totalPlaces() { return totalPlaces; }
    public int occupiedPlaces() { return occupiedPlaces; }
    public int availablePlaces() { return availablePlaces; }
    public int reservedPlaces() { return reservedPlaces; }
    public double occupancyRate() { return occupancyRate; }
    public ParkingStatus status() { return status; }
    public int threshold() { return threshold; }
    public long lastSeen() { return lastSeen; }
    public String places() { return places; }
}
