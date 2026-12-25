package ma.parknet.server.rmi;

import java.rmi.RemoteException;
import java.rmi.server.UnicastRemoteObject;
import java.util.List;
import ma.parknet.server.model.*;
import ma.parknet.server.service.*;

/**
 * Implémentation RMI : délègue aux mêmes services métier que l'API REST.
 * Exportée sur le port RMI objet (1100), enregistrée dans le registre (1099).
 * Appelée par les threads RMI du serveur : un par appel distant, créés par Java.
 */
public class ParkNetRemoteImpl extends UnicastRemoteObject implements ParkNetRemote {
    private static final long serialVersionUID = 1L;
    private final transient AuthService auth;
    private final transient ParkingService parkings;
    private final transient ReservationService reservations;
    private final transient HistoryService history;
    private final transient SettingsService settings;

    public ParkNetRemoteImpl(int port, AuthService auth, ParkingService parkings,
                             ReservationService reservations, HistoryService history,
                             SettingsService settings) throws RemoteException {
        super(port);
        this.auth = auth;
        this.parkings = parkings;
        this.reservations = reservations;
        this.history = history;
        this.settings = settings;
    }

    private static boolean isAdmin(User u) { return u.role() == Role.ADMIN; }

    public String login(String username, String password) throws ServiceException {
        return auth.login(username, password);
    }

    public List<ParkingInfo> listParkings(String token) throws ServiceException {
        auth.requireUser(token);
        return parkings.listParkings();
    }

    public ParkingInfo getParking(String token, String parkingId) throws ServiceException {
        auth.requireUser(token);
        return parkings.getParking(parkingId);
    }

    public Reservation reserve(String token, String parkingId, int place, String plate) throws ServiceException {
        User u = auth.requireUser(token);
        return reservations.reserve(parkingId, place, u.username(), plate);
    }

    public Reservation checkIn(String token, String reservationId) throws ServiceException {
        User u = auth.requireUser(token);
        return reservations.checkIn(reservationId, u.username(), isAdmin(u));
    }

    public Reservation release(String token, String reservationId) throws ServiceException {
        User u = auth.requireUser(token);
        return reservations.release(reservationId, u.username(), isAdmin(u));
    }

    public Reservation cancel(String token, String reservationId) throws ServiceException {
        User u = auth.requireUser(token);
        return reservations.cancel(reservationId, u.username(), isAdmin(u));
    }

    public List<Reservation> listReservations(String token) throws ServiceException {
        User u = auth.requireUser(token);
        return reservations.listReservations(u.username(), isAdmin(u));
    }

    public List<HistoryEntry> history(String token, int limit) throws ServiceException {
        auth.requireAdmin(token);
        return history.listEntries(null, null, Math.max(1, Math.min(limit, settings.get(SettingsService.HISTORY_RMI_MAX))));
    }
}
