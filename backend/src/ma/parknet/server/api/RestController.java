package ma.parknet.server.api;

import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import ma.parknet.common.Config;
import ma.parknet.common.Json;
import ma.parknet.common.Log;
import ma.parknet.server.model.Alert;
import ma.parknet.server.model.HistoryEntry;
import ma.parknet.server.model.HistoryType;
import ma.parknet.server.model.ParkingInfo;
import ma.parknet.server.model.Reservation;
import ma.parknet.server.model.Role;
import ma.parknet.server.model.User;
import ma.parknet.server.service.AgentGateway;
import ma.parknet.server.service.AuthService;
import ma.parknet.server.service.HistoryService;
import ma.parknet.server.service.NotificationService;
import ma.parknet.server.service.ParkingService;
import ma.parknet.server.service.ReservationService;
import ma.parknet.server.service.ServiceException;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Façade REST du site web (cadrage §4.8) : traduit une requête HTTP en un appel de service, et une
 * {@link ServiceException} en code HTTP. Aucune règle métier ici (réservation, rôles, seuils : voir server.service).
 * Threads : un pool de workers « http-1..N » traite les requêtes en parallèle ; la classe est sans état modifiable,
 * la cohérence des données est assurée par les services.
 */
public class RestController {

    private static final int MAX_BODY_BYTES = 64 * 1024;
    private static final int DEFAULT_HISTORY_LIMIT = 100;
    private static final int MAX_HISTORY_LIMIT = 1000;
    private static final int MAX_OUTAGE_SECONDS = 3600;
    /** Commandes de pilotage acceptées par les agents (README §5.4). */
    private static final Set<String> CONTROL_ACTIONS = Set.of("OUTAGE", "ANOMALY", "FILL", "EMPTY", "AUTO");
    private static final Map<String, String> MIME = Map.of(
            "html", "text/html; charset=utf-8", "js", "text/javascript; charset=utf-8",
            "css", "text/css; charset=utf-8", "png", "image/png", "svg", "image/svg+xml",
            "ico", "image/x-icon", "json", "application/json; charset=utf-8");

    private final Config config;
    private final AuthService auth;
    private final ParkingService parkings;
    private final ReservationService reservations;
    private final HistoryService history;
    private final NotificationService notifications;
    private final AgentGateway agents;
    private final Path webRoot;

    private HttpServer http;
    private ExecutorService workers;

    /** Requête en cours de traitement : évite de passer cinq paramètres à chaque méthode de route. */
    private record Req(HttpExchange ex, String method, String[] seg, String token) { }

    /**
     * @param agents nécessaire à la seule route de pilotage des agents (POST /api/parkings/{id}/control) :
     *               le constructeur du README (6 paramètres) ne permettait pas d'y accéder.
     */
    public RestController(Config config, AuthService auth, ParkingService parkings, ReservationService reservations,
                          HistoryService history, NotificationService notifications, AgentGateway agents) {
        this.config = config;
        this.auth = auth;
        this.parkings = parkings;
        this.reservations = reservations;
        this.history = history;
        this.notifications = notifications;
        this.agents = agents;
        this.webRoot = Path.of(config.str("web.dir", "frontend/dist")).toAbsolutePath().normalize();
    }

    public void start() {
        int port = config.integer("http.port", 8080);
        try {
            http = HttpServer.create(new InetSocketAddress(port), 0);
        } catch (IOException e) {
            throw new UncheckedIOException("Port HTTP " + port + " indisponible (déjà utilisé ?)", e);
        }
        AtomicInteger counter = new AtomicInteger();
        workers = Executors.newFixedThreadPool(config.integer("http.threads", 16), r -> {
            Thread t = new Thread(r, "http-" + counter.incrementAndGet());
            t.setDaemon(true);
            return t;
        });
        http.setExecutor(workers);
        http.createContext("/api/", this::handleApi);
        http.createContext("/", this::handleStatic);
        http.start();
        Log.info("API REST et site web : http://localhost:" + port + " (fichiers web : " + webRoot + ")");
    }

    public void stop() {
        if (http != null) http.stop(0);
        if (workers != null) workers.shutdownNow();
    }

    // ================================================================ aiguillage

    private void handleApi(HttpExchange ex) throws IOException {
        try (ex) {
            try {
                route(ex);
            } catch (ServiceException e) {
                sendJson(ex, e.status, Json.obj("error", e.getMessage()));
            } catch (IllegalArgumentException e) {
                sendJson(ex, 400, Json.obj("error", "Requête invalide"));
            } catch (RuntimeException e) {
                Log.info("Erreur interne sur " + ex.getRequestMethod() + " " + ex.getRequestURI().getPath() + " : " + describe(e));
                sendJson(ex, 500, Json.obj("error", "Erreur interne du serveur"));
            }
        }
    }

    private void route(HttpExchange ex) throws IOException, ServiceException {
        // Le contexte « /api/ » garantit le préfixe : on retire « /api/ » puis on découpe le reste.
        String path = ex.getRequestURI().getPath().substring("/api/".length());
        String[] seg = path.isEmpty() ? new String[0] : path.split("/");
        Req r = new Req(ex, ex.getRequestMethod(), seg, bearerToken(ex));
        switch (seg.length == 0 ? "" : seg[0]) {
            case "login" -> login(r);
            case "register" -> register(r);
            case "logout" -> logout(r);
            case "parkings" -> parkingsRoute(r);
            case "reservations" -> reservationsRoute(r);
            case "alerts" -> alertsRoute(r);
            case "history" -> historyRoute(r);
            case "stats" -> statsRoute(r);
            case "export" -> exportRoute(r);
            case "settings" -> settingsRoute(r);
            case "users" -> usersRoute(r);
            default -> throw notFound();
        }
    }

    // ================================================================ routes

    private void login(Req r) throws IOException, ServiceException {
        allow(r, "POST");
        Map<String, Object> body = body(r.ex);
        String token = auth.login(required(body, "username"), required(body, "password"));
        sendJson(r.ex, 200, session(token));
    }

    /**
     * Inscription publique (sans jeton). Le rôle est toujours USER : le champ « role » éventuellement présent
     * dans la requête est ignoré, seul un administrateur peut créer ou promouvoir un administrateur.
     * Le compte est enregistré par AuthService (fichier users.tsv, mot de passe haché), puis connecté aussitôt.
     */
    private void register(Req r) throws IOException, ServiceException {
        allow(r, "POST");
        Map<String, Object> body = body(r.ex);
        String username = required(body, "username");
        String password = required(body, "password");
        auth.createUser(username, password, Role.USER);
        sendJson(r.ex, 201, session(auth.login(username, password)));
    }

    private Map<String, Object> session(String token) throws ServiceException {
        User u = auth.requireUser(token);
        return Json.obj("token", token, "username", u.username(), "role", String.valueOf(u.role()));
    }

    private void logout(Req r) throws IOException, ServiceException {
        allow(r, "POST");
        user(r);
        auth.logout(r.token);
        sendJson(r.ex, 200, Json.obj("ok", true));
    }

    private void parkingsRoute(Req r) throws IOException, ServiceException {
        user(r);
        if (r.seg.length == 1) {
            allow(r, "GET");
            Map<String, String> q = query(r.ex);
            String text = blankToNull(q.get("q")), city = blankToNull(q.get("city"));
            boolean onlyAvailable = "true".equals(q.get("available"));
            List<ParkingInfo> list = (text == null && city == null && !onlyAvailable)
                    ? parkings.listParkings()
                    : parkings.searchParkings(text, city, onlyAvailable);
            sendJson(r.ex, 200, list.stream().map(RestController::toJson).toList());
        } else if (r.seg.length == 2) {
            allow(r, "GET");
            sendJson(r.ex, 200, toJson(parkings.getParking(r.seg[1])));
        } else if (r.seg.length == 3 && r.seg[2].equals("control")) {
            allow(r, "POST");
            admin(r);
            control(r, r.seg[1]);
        } else {
            throw notFound();
        }
    }

    /** Pilotage de démonstration d'un agent : la validation de forme se fait ici, l'envoi TCP dans l'AgentGateway. */
    private void control(Req r, String parkingId) throws IOException, ServiceException {
        Map<String, Object> body = body(r.ex);
        String action = required(body, "action");
        if (!CONTROL_ACTIONS.contains(action)) throw new ServiceException(400, "Commande inconnue : " + action);
        int seconds = body.get("seconds") == null ? 0 : integer(body, "seconds");
        if (action.equals("OUTAGE") && (seconds < 1 || seconds > MAX_OUTAGE_SECONDS)) {
            throw new ServiceException(400, "Durée de panne invalide (1 à " + MAX_OUTAGE_SECONDS + " secondes)");
        }
        agents.sendControl(parkingId, action, seconds);
        sendJson(r.ex, 200, Json.obj("ok", true));
    }

    private void reservationsRoute(Req r) throws IOException, ServiceException {
        User me = user(r);
        boolean isAdmin = me.role() == Role.ADMIN;
        if (r.seg.length == 1 && r.method.equals("GET")) {
            sendJson(r.ex, 200, reservations.listReservations(me.username(), isAdmin).stream().map(RestController::toJson).toList());
        } else if (r.seg.length == 1) {
            allow(r, "POST");
            Map<String, Object> b = body(r.ex);
            Reservation created = reservations.reserve(required(b, "parkingId"), integer(b, "place"), me.username(), required(b, "plate"));
            sendJson(r.ex, 201, toJson(created));
        } else if (r.seg.length == 3) {
            allow(r, "POST");
            String id = r.seg[1];
            Reservation result = switch (r.seg[2]) {
                case "cancel" -> reservations.cancel(id, me.username(), isAdmin);
                case "checkin" -> reservations.checkIn(id, me.username(), isAdmin);
                case "release" -> reservations.release(id, me.username(), isAdmin);
                default -> throw notFound();
            };
            sendJson(r.ex, 200, toJson(result));
        } else {
            throw notFound();
        }
    }

    private void alertsRoute(Req r) throws IOException, ServiceException {
        allow(r, "GET");
        user(r);
        sendJson(r.ex, 200, notifications.listAlerts().stream().map(RestController::toJson).toList());
    }

    private void historyRoute(Req r) throws IOException, ServiceException {
        allow(r, "GET");
        admin(r);
        Map<String, String> q = query(r.ex);
        int limit = DEFAULT_HISTORY_LIMIT;
        if (q.get("limit") != null) {
            try {
                limit = Math.max(1, Math.min(MAX_HISTORY_LIMIT, Integer.parseInt(q.get("limit"))));
            } catch (NumberFormatException e) {
                throw new ServiceException(400, "Paramètre « limit » invalide");
            }
        }
        String type = blankToNull(q.get("type"));
        HistoryType historyType = type == null ? null : parseEnum(HistoryType::valueOf, type, "Type d'historique inconnu : " + type);
        List<HistoryEntry> entries = history.listEntries(historyType, blankToNull(q.get("parkingId")), limit);
        sendJson(r.ex, 200, entries.stream().map(RestController::toJson).toList());
    }

    private void statsRoute(Req r) throws IOException, ServiceException {
        allow(r, "GET");
        admin(r);
        sendJson(r.ex, 200, Json.obj(
                "globalOccupancyRate", finite(parkings.getGlobalOccupancyRate()),
                "globalThreshold", parkings.getGlobalThreshold(),
                "parkings", parkings.listParkings().stream().map(RestController::toJson).toList()));
    }

    private void exportRoute(Req r) throws IOException, ServiceException {
        allow(r, "GET");
        admin(r);
        if (r.seg.length != 2) throw notFound();
        switch (r.seg[1]) {
            case "history.csv" -> sendCsv(r.ex, "history.csv", history.exportCsv());
            case "stats-occupation.csv" -> sendCsv(r.ex, "stats-occupation.csv", statsCsv());
            default -> throw notFound();
        }
    }

    private void settingsRoute(Req r) throws IOException, ServiceException {
        if (r.seg.length != 2 || !r.seg[1].equals("threshold")) throw notFound();
        allow(r, "PUT");
        User me = admin(r);
        int value = integer(body(r.ex), "value");
        if (value < 1 || value > 100) throw new ServiceException(400, "Le seuil doit être compris entre 1 et 100 %");
        parkings.setGlobalThreshold(value, me.username());
        sendJson(r.ex, 200, Json.obj("threshold", parkings.getGlobalThreshold()));
    }

    private void usersRoute(Req r) throws IOException, ServiceException {
        admin(r);
        if (r.seg.length == 1 && r.method.equals("GET")) {
            sendJson(r.ex, 200, auth.listUsers().stream().map(RestController::toJson).toList());
        } else if (r.seg.length == 1) {
            allow(r, "POST");
            Map<String, Object> b = body(r.ex);
            String username = required(b, "username");
            Role role = roleOf(b);
            auth.createUser(username, required(b, "password"), role);
            sendJson(r.ex, 201, Json.obj("username", username, "role", String.valueOf(role)));
        } else if (r.seg.length == 2 && r.method.equals("PUT")) {
            Role role = roleOf(body(r.ex));
            auth.setUserRole(r.seg[1], role);
            sendJson(r.ex, 200, Json.obj("username", r.seg[1], "role", String.valueOf(role)));
        } else if (r.seg.length == 2) {
            allow(r, "DELETE");
            auth.deleteUser(r.seg[1]);
            sendJson(r.ex, 200, Json.obj("ok", true));
        } else {
            throw notFound();
        }
    }

    // ================================================================ authentification et validation

    private static String bearerToken(HttpExchange ex) {
        String h = ex.getRequestHeaders().getFirst("Authorization");
        return h != null && h.startsWith("Bearer ") ? h.substring(7).trim() : null;
    }

    private User user(Req r) throws ServiceException {
        if (r.token == null) throw new ServiceException(401, "Authentification requise");
        return auth.requireUser(r.token);
    }

    private User admin(Req r) throws ServiceException {
        if (r.token == null) throw new ServiceException(401, "Authentification requise");
        return auth.requireAdmin(r.token);
    }

    private static void allow(Req r, String method) throws ServiceException {
        if (!r.method.equals(method)) throw new ServiceException(405, "Méthode non autorisée");
    }

    private static ServiceException notFound() {
        return new ServiceException(404, "Route inconnue");
    }

    private static String required(Map<String, Object> body, String key) throws ServiceException {
        Object v = body.get(key);
        if (v == null || v.toString().isBlank()) throw new ServiceException(400, "Champ obligatoire manquant : " + key);
        return v.toString();
    }

    private static int integer(Map<String, Object> body, String key) throws ServiceException {
        if (body.get(key) instanceof Number n) return n.intValue();
        throw new ServiceException(400, "Champ numérique manquant ou invalide : " + key);
    }

    private static Role roleOf(Map<String, Object> body) throws ServiceException {
        String role = body.get("role") == null ? "USER" : body.get("role").toString();
        return parseEnum(Role::valueOf, role, "Rôle inconnu : " + role);
    }

    private static <E> E parseEnum(java.util.function.Function<String, E> parser, String value, String message) throws ServiceException {
        try {
            return parser.apply(value);
        } catch (IllegalArgumentException e) {
            throw new ServiceException(400, message);
        }
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    // ================================================================ lecture de la requête

    private static Map<String, Object> body(HttpExchange ex) throws IOException, ServiceException {
        byte[] raw = ex.getRequestBody().readNBytes(MAX_BODY_BYTES + 1);
        if (raw.length > MAX_BODY_BYTES) throw new ServiceException(413, "Requête trop volumineuse");
        return Json.parseObject(new String(raw, StandardCharsets.UTF_8));
    }

    private static Map<String, String> query(HttpExchange ex) {
        Map<String, String> out = new HashMap<>();
        String raw = ex.getRequestURI().getRawQuery();
        if (raw == null) return out;
        for (String pair : raw.split("&")) {
            String[] kv = pair.split("=", 2);
            if (kv.length == 2) out.put(URLDecoder.decode(kv[0], StandardCharsets.UTF_8), URLDecoder.decode(kv[1], StandardCharsets.UTF_8));
        }
        return out;
    }

    // ================================================================ modèle -> JSON
    // Seul endroit qui dépend des accesseurs des classes de server.model : à adapter ici si un nom change.

    private static Map<String, Object> toJson(ParkingInfo p) {
        return Json.obj("parkingId", p.parkingId(), "name", p.name(), "city", p.city(), "address", p.address(),
                "totalPlaces", p.totalPlaces(), "occupiedPlaces", p.occupiedPlaces(),
                "availablePlaces", p.availablePlaces(), "reservedPlaces", p.reservedPlaces(),
                "occupancyRate", finite(p.occupancyRate()), "status", String.valueOf(p.status()),
                "threshold", p.threshold(), "lastSeen", p.lastSeen(), "places", p.places());
    }

    private static Map<String, Object> toJson(Reservation r) {
        return Json.obj("id", r.id, "parkingId", r.parkingId, "place", r.place, "username", r.username,
                "plate", r.plate, "status", String.valueOf(r.getStatus()),
                "createdAt", r.createdAt, "expiresAt", r.expiresAt);
    }

    private static Map<String, Object> toJson(HistoryEntry e) {
        return Json.obj("time", e.time(), "type", String.valueOf(e.type()), "parkingId", e.parkingId(),
                "username", e.username(), "message", e.message());
    }

    private static Map<String, Object> toJson(Alert a) {
        return Json.obj("time", a.time(), "type", String.valueOf(a.type()), "parkingId", a.parkingId(),
                "message", a.message(), "active", a.active());
    }

    private static Map<String, Object> toJson(User u) {
        return Json.obj("username", u.username(), "role", String.valueOf(u.role()));
    }

    /** NaN et l'infini ne sont pas du JSON valide (taux d'occupation d'un parking sans place, par exemple). */
    private static double finite(double v) {
        return Double.isNaN(v) || Double.isInfinite(v) ? 0 : v;
    }

    // ================================================================ CSV

    /** Statistiques d'occupation au format Excel français (séparateur « ; », virgule décimale). */
    private String statsCsv() {
        StringBuilder sb = new StringBuilder("Parking;Nom;Ville;Total;Occupées;Libres;Réservées;Taux d'occupation (%);Statut\r\n");
        for (ParkingInfo p : parkings.listParkings()) {
            sb.append(String.join(";", csvCell(p.parkingId()), csvCell(p.name()), csvCell(p.city()),
                    String.valueOf(p.totalPlaces()), String.valueOf(p.occupiedPlaces()), String.valueOf(p.availablePlaces()),
                    String.valueOf(p.reservedPlaces()), rate(p.occupancyRate()), String.valueOf(p.status()))).append("\r\n");
        }
        sb.append("GLOBAL;;;;;;;").append(rate(parkings.getGlobalOccupancyRate())).append(";\r\n");
        return sb.toString();
    }

    private static String rate(double v) {
        return String.format(Locale.FRANCE, "%.1f", finite(v));
    }

    private static String csvCell(String s) {
        if (s == null) return "";
        return s.contains(";") || s.contains("\"") || s.contains("\n") ? "\"" + s.replace("\"", "\"\"") + "\"" : s;
    }

    // ================================================================ réponses

    private static void sendJson(HttpExchange ex, int status, Object value) throws IOException {
        send(ex, status, "application/json; charset=utf-8", Json.stringify(value).getBytes(StandardCharsets.UTF_8));
    }

    private static void sendCsv(HttpExchange ex, String filename, String content) throws IOException {
        ex.getResponseHeaders().set("Content-Disposition", "attachment; filename=\"" + filename + "\"");
        // Le BOM UTF-8 permet à Excel d'afficher correctement les accents.
        String text = content.startsWith("\uFEFF") ? content : "\uFEFF" + content;
        send(ex, 200, "text/csv; charset=utf-8", text.getBytes(StandardCharsets.UTF_8));
    }

    private static void send(HttpExchange ex, int status, String contentType, byte[] data) throws IOException {
        Headers h = ex.getResponseHeaders();
        h.set("Content-Type", contentType);
        h.set("Cache-Control", "no-store");
        h.set("X-Content-Type-Options", "nosniff");
        if (data.length == 0) {
            ex.sendResponseHeaders(status, -1);
            return;
        }
        ex.sendResponseHeaders(status, data.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(data);
        }
    }

    private static String describe(Throwable e) {
        StackTraceElement[] st = e.getStackTrace();
        return e + (st.length > 0 ? " à " + st[0] : "");
    }

    // ================================================================ site web (fichiers statiques)

    private void handleStatic(HttpExchange ex) throws IOException {
        try (ex) {
            if (!ex.getRequestMethod().equals("GET")) {
                send(ex, 405, "text/plain; charset=utf-8", "Méthode non autorisée".getBytes(StandardCharsets.UTF_8));
                return;
            }
            String path = ex.getRequestURI().getPath();
            Path file;
            try {
                file = webRoot.resolve(path.equals("/") ? "index.html" : path.substring(1)).normalize();
            } catch (InvalidPathException e) {
                file = webRoot; // refusé juste en dessous
            }
            if (!file.startsWith(webRoot) || !Files.isRegularFile(file)) {
                String hint = Files.isRegularFile(webRoot.resolve("index.html")) ? "Page introuvable."
                        : "Interface web introuvable : lancez « npm install && npm run build » dans le dossier frontend.";
                send(ex, 404, "text/plain; charset=utf-8", hint.getBytes(StandardCharsets.UTF_8));
                return;
            }
            String name = file.getFileName().toString();
            String ext = name.contains(".") ? name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT) : "";
            send(ex, 200, MIME.getOrDefault(ext, "application/octet-stream"), Files.readAllBytes(file));
        }
    }
}
