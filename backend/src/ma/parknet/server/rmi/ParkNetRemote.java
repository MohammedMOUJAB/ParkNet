package ma.parknet.server.rmi;

import ma.parknet.server.model.*;
import ma.parknet.server.service.ServiceException;

import java.rmi.Remote;
import java.rmi.RemoteException;
import java.util.List;

/** Interface distante Java RMI du serveur central. */
public interface ParkNetRemote extends Remote {
    String login(String username, String password) throws RemoteException, ServiceException;
    List<ParkingInfo> listParkings(String token) throws RemoteException, ServiceException;
    ParkingInfo getParking(String token, String parkingId) throws RemoteException, ServiceException;
    Reservation reserve(String token, String parkingId, int place, String plate) throws RemoteException, ServiceException;
    Reservation checkIn(String token, String reservationId) throws RemoteException, ServiceException;
    Reservation release(String token, String reservationId) throws RemoteException, ServiceException;
    Reservation cancel(String token, String reservationId) throws RemoteException, ServiceException;
    List<Reservation> listReservations(String token) throws RemoteException, ServiceException;
    List<HistoryEntry> history(String token, int limit) throws RemoteException, ServiceException;
}
