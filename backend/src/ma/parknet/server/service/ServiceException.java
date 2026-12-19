package ma.parknet.server.service;

/** Erreur métier, avec le code HTTP correspondant pour l'API REST. */
public class ServiceException extends Exception {
    private static final long serialVersionUID = 1L;
    public final int status;

    public ServiceException(int status, String message) {
        super(message);
        this.status = status;
    }
}
