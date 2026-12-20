package ma.parknet.server.rmi;

import java.rmi.RemoteException;
import java.rmi.server.UnicastRemoteObject;
import java.util.List;
import ma.parknet.server.model.*;
import ma.parknet.server.model.User.Role;
import ma.parknet.server.service.*;

/** Implémentation RMI : elle délègue aux mêmes services métier que l'API REST. */
public class ParkNetRemoteImpl extends UnicastRemoteObject implements ParkNetRemote {
    private static final long serialVersionUID = 1L;
    private final transient AuthService auth;
    private final transient ParkingService parkings;
    private final transient ReservationService reservations;
    private final transient HistoryService history;

    public ParkNetRemoteImpl(int port, AuthService auth, ParkingService parkings,
                             ReservationService reservations, HistoryService history) throws RemoteException {
        super(port);
        this.auth = auth;
        this.parkings = parkings;
        this.reservations = reservations;
        this.history = history;
    }

    private static boolean admin(User u) { return u.role() == Role.ADMIN; }

    public String login(String username, String password) throws ServiceException {
        return auth.login(username, password);
    }
    public List<ParkingInfo> listParkings(String token) throws ServiceException {
        auth.requireUser(token);
        return parkings.list();
    }
    public ParkingInfo getParking(String token, String id) throws ServiceException {
        auth.requireUser(token);
        return parkings.info(parkings.get(id));
    }
    public Reservation reserve(String token, String parkingId, int place, String plate) throws ServiceException {
        return reservations.reserve(parkingId, place, auth.requireUser(token).username(), plate);
    }
    public Reservation checkIn(String token, String id) throws ServiceException {
        User u = auth.requireUser(token);
        return reservations.checkIn(id, u.username(), admin(u));
    }
    public Reservation release(String token, String id) throws ServiceException {
        User u = auth.requireUser(token);
        return reservations.release(id, u.username(), admin(u));
    }
    public Reservation cancel(String token, String id) throws ServiceException {
        User u = auth.requireUser(token);
        return reservations.cancel(id, u.username(), admin(u));
    }
    public List<Reservation> listReservations(String token) throws ServiceException {
        User u = auth.requireUser(token);
        return reservations.list(u.username(), admin(u));
    }
    public List<HistoryEntry> history(String token, int limit) throws ServiceException {
        auth.requireAdmin(token);
        return history.query(null, null, Math.max(1, Math.min(limit, 1000)));
    }
}
