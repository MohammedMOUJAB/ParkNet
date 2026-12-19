package ma.parknet.server.api;

import com.sun.net.httpserver.*;
import ma.parknet.common.*;
import ma.parknet.server.model.*;
import ma.parknet.server.service.*;

import java.io.*;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.Executors;

/** Contrôleur REST (le « C » du MVC) + service des fichiers statiques de l'interface web. */
public class RestController {
    private final HttpServer http;
    private final AuthService auth;
    private final ParkingService parkings;
    private final ReservationService reservations;
    private final HistoryService history;
    private final NotificationService notifications;
    private final AgentGateway agents;
    private final Path webRoot;
    private final int wsPort;

    public RestController(int port, int wsPort, Path webRoot, AuthService auth, ParkingService parkings,
                          ReservationService reservations, HistoryService history,
                          NotificationService notifications, AgentGateway agents) throws IOException {
        this.auth = auth;
        this.parkings = parkings;
        this.reservations = reservations;
        this.history = history;
        this.notifications = notifications;
        this.agents = agents;
        this.webRoot = webRoot.toAbsolutePath().normalize();
        this.wsPort = wsPort;
        http = HttpServer.create(new InetSocketAddress(port), 0);
        http.createContext("/api/", this::api);
        http.createContext("/", this::staticFile);
        http.setExecutor(Executors.newFixedThreadPool(32));
    }

    public void start() {
        http.start();
        Log.info("API REST + site web : http://localhost:" + http.getAddress().getPort());
    }

    private void api(HttpExchange ex) throws IOException {
        try (ex) {
            try {
                route(ex);
            } catch (ServiceException e) {
                json(ex, e.status, Json.obj("error", e.getMessage()));
            } catch (IllegalArgumentException e) {
                json(ex, 400, Json.obj("error", "Requête invalide"));
            } catch (RuntimeException e) {
                e.printStackTrace();
                json(ex, 500, Json.obj("error", "Erreur interne du serveur"));
            }
        }
    }

    private void route(HttpExchange ex) throws IOException, ServiceException {
        String method = ex.getRequestMethod();
        String[] p = ex.getRequestURI().getPath().substring(5).split("/");
        String header = ex.getRequestHeaders().getFirst("Authorization");
        String token = header != null && header.startsWith("Bearer ") ? header.substring(7) : null;
        String route = method + " " + p[0] + (p.length > 1 ? "/" + p[1] : "");

        // Routes publiques
        switch (route) {
            case "POST auth/login" -> {
                Map<String, Object> b = body(ex);
                String t = auth.login(Json.getString(b, "username"), Json.getString(b, "password"));
                User u = auth.require(t);
                json(ex, 200, Json.obj("token", t, "username", u.username(), "role", u.role().name(), "wsPort", wsPort));
                return;
            }
            case "POST auth/register" -> {
                Map<String, Object> b = body(ex);
                auth.create(Json.getString(b, "username"), Json.getString(b, "password"), User.Role.USER);
                json(ex, 201, Json.obj("ok", true));
                return;
            }
            default -> {}
        }

        User me = auth.require(token);
        boolean admin = me.role() == User.Role.ADMIN;

        switch (p[0]) {
            case "auth" -> {
                if (route.equals("POST auth/logout")) {
                    auth.logout(token);
                    json(ex, 200, Json.obj("ok", true));
                } else if (route.equals("GET auth/me")) {
                    json(ex, 200, Json.obj("username", me.username(), "role", me.role().name(), "wsPort", wsPort));
                } else notFound();
            }
            case "parkings" -> {
                if (!method.equals("GET")) notFound();
                if (p.length == 1) {
                    json(ex, 200, parkings.list().stream().map(ParkingInfo::toMap).toList());
                } else json(ex, 200, parkings.info(parkings.get(p[1])).toMap());
            }
            case "reservations" -> {
                if (p.length == 1 && method.equals("GET")) {
                    json(ex, 200, reservations.list(me.username(), admin).stream().map(Reservation::toMap).toList());
                } else if (p.length == 1 && method.equals("POST")) {
                    Map<String, Object> b = body(ex);
                    Reservation r = reservations.reserve(Json.getString(b, "parkingId"),
                            Json.getInt(b, "place", -1), me.username(), Json.getString(b, "plate"));
                    json(ex, 201, r.toMap());
                } else if (p.length == 3 && method.equals("POST")) {
                    Reservation r = switch (p[2]) {
                        case "cancel" -> reservations.cancel(p[1], me.username(), admin);
                        case "checkin" -> reservations.checkIn(p[1], me.username(), admin);
                        case "release" -> reservations.release(p[1], me.username(), admin);
                        default -> throw new ServiceException(404, "Action inconnue");
                    };
                    json(ex, 200, r.toMap());
                } else notFound();
            }
            case "notifications" -> json(ex, 200, notifications.list());
            case "admin" -> {
                auth.requireAdmin(token);
                admin(ex, method, p, me);
            }
            default -> notFound();
        }
    }

    private void admin(HttpExchange ex, String method, String[] p, User me) throws IOException, ServiceException {
        String what = p.length > 1 ? p[1] : "";
        switch (method + " " + what) {
            case "GET history" -> {
                Map<String, String> q = query(ex);
                json(ex, 200, history.query(q.get("type"), q.get("parkingId"), 500).stream().map(HistoryEntry::toMap).toList());
            }
            case "GET export" -> {
                String kind = p.length > 2 ? p[2] : "history";
                if (kind.equals("history")) csv(ex, "parknet-historique.csv", history.toCsv());
                else if (kind.equals("stats")) csv(ex, "parknet-statistiques.csv", statsCsv());
                else notFound();
            }
            case "GET settings" -> json(ex, 200, Json.obj("threshold", parkings.getGlobalThreshold()));
            case "POST threshold" -> {
                Map<String, Object> b = body(ex);
                parkings.setThreshold(Json.getString(b, "parkingId"), Json.getInt(b, "value", -1), me.username());
                json(ex, 200, Json.obj("ok", true));
            }
            case "POST control" -> {
                Map<String, Object> b = body(ex);
                String action = Json.getString(b, "action");
                if (action == null || !List.of("OUTAGE", "ANOMALY", "FILL", "EMPTY", "AUTO").contains(action))
                    throw new ServiceException(400, "Commande inconnue");
                int seconds = Math.max(5, Math.min(600, Json.getInt(b, "seconds", 30)));
                agents.control(Json.getString(b, "parkingId"), action, seconds);
                json(ex, 200, Json.obj("ok", true));
            }
            case "GET users" -> json(ex, 200, auth.list().stream()
                    .map(u -> Json.obj("username", u.username(), "role", u.role().name())).toList());
            case "POST users" -> {
                Map<String, Object> b = body(ex);
                auth.create(Json.getString(b, "username"), Json.getString(b, "password"), role(b));
                json(ex, 201, Json.obj("ok", true));
            }
            case "PUT users" -> {
                if (p.length != 3) notFound();
                auth.setRole(p[2], role(body(ex)), me.username());
                json(ex, 200, Json.obj("ok", true));
            }
            case "DELETE users" -> {
                if (p.length != 3) notFound();
                auth.delete(p[2], me.username());
                json(ex, 200, Json.obj("ok", true));
            }
            default -> notFound();
        }
    }

    private static User.Role role(Map<String, Object> b) {
        return User.Role.valueOf(String.valueOf(b.get("role")));
    }

    private String statsCsv() {
        StringBuilder sb = new StringBuilder("﻿Parking;Nom;Ville;Total;Libres;Occupées;Réservées;Taux d'occupation (%);État\r\n");
        for (ParkingInfo i : parkings.list()) {
            sb.append(String.join(";", i.id(), HistoryService.csv(i.name()), HistoryService.csv(i.city()),
                    "" + i.total(), "" + i.available(), "" + i.occupied(), "" + i.reserved(),
                    String.valueOf(i.occupancyRate()).replace('.', ','), i.online() ? "En ligne" : "Inactif")).append("\r\n");
        }
        return sb.toString();
    }

    private static void notFound() throws ServiceException {
        throw new ServiceException(404, "Route inconnue");
    }

    private Map<String, Object> body(HttpExchange ex) throws IOException, ServiceException {
        byte[] b = ex.getRequestBody().readNBytes(65_537);
        if (b.length > 65_536) throw new ServiceException(413, "Requête trop volumineuse");
        return Json.parseObject(new String(b, StandardCharsets.UTF_8));
    }

    private Map<String, String> query(HttpExchange ex) {
        Map<String, String> out = new HashMap<>();
        String q = ex.getRequestURI().getRawQuery();
        if (q == null) return out;
        for (String kv : q.split("&")) {
            String[] a = kv.split("=", 2);
            if (a.length == 2) out.put(a[0], java.net.URLDecoder.decode(a[1], StandardCharsets.UTF_8));
        }
        return out;
    }

    private void json(HttpExchange ex, int status, Object value) throws IOException {
        send(ex, status, "application/json; charset=utf-8", Json.stringify(value).getBytes(StandardCharsets.UTF_8));
    }

    private void csv(HttpExchange ex, String name, String content) throws IOException {
        ex.getResponseHeaders().set("Content-Disposition", "attachment; filename=\"" + name + "\"");
        send(ex, 200, "text/csv; charset=utf-8", content.getBytes(StandardCharsets.UTF_8));
    }

    private void send(HttpExchange ex, int status, String type, byte[] data) throws IOException {
        ex.getResponseHeaders().set("Content-Type", type);
        ex.sendResponseHeaders(status, data.length == 0 ? -1 : data.length);
        ex.getResponseBody().write(data);
    }

    private void staticFile(HttpExchange ex) throws IOException {
        try (ex) {
            String path = ex.getRequestURI().getPath();
            Path f = webRoot.resolve(path.equals("/") ? "index.html" : path.substring(1)).normalize();
            if (!f.startsWith(webRoot) || !Files.isRegularFile(f)) f = webRoot.resolve("index.html");
            if (!Files.isRegularFile(f)) {
                send(ex, 404, "text/plain; charset=utf-8", "Interface web introuvable (dossier frontend/dist).".getBytes(StandardCharsets.UTF_8));
                return;
            }
            String n = f.getFileName().toString();
            String type = n.endsWith(".html") ? "text/html; charset=utf-8" : n.endsWith(".js") ? "text/javascript; charset=utf-8"
                    : n.endsWith(".css") ? "text/css; charset=utf-8" : n.endsWith(".png") ? "image/png"
                    : n.endsWith(".svg") ? "image/svg+xml" : "application/octet-stream";
            send(ex, 200, type, Files.readAllBytes(f));
        }
    }
}
