package ma.parknet.server.model;

import ma.parknet.common.Json;

import java.io.Serializable;
import java.util.Map;

/** Vue d'un parking envoyée aux clients (REST et RMI). */
public record ParkingInfo(String id, String name, String city, String address,
                          int total, int available, int occupied, int reserved,
                          double occupancyRate, boolean online, int threshold,
                          boolean alerting, long lastSeen, String places) implements Serializable {
    public Map<String, Object> toMap() {
        return Json.obj("id", id, "name", name, "city", city, "address", address,
                "total", total, "available", available, "occupied", occupied, "reserved", reserved,
                "occupancyRate", occupancyRate, "online", online, "threshold", threshold,
                "alerting", alerting, "lastSeen", lastSeen, "places", places);
    }
}
