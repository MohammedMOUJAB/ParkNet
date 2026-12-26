package ma.parknet.server.model;

/**
 * Statut d'une réservation (README, partie 3).
 * EN_ATTENTE n'existe que dans le serveur, pendant l'attente de l'ACK de l'agent :
 * un client ne le reçoit jamais.
 */
public enum ReservationStatus { EN_ATTENTE, ACTIVE, UTILISEE, LIBEREE, ANNULEE, EXPIREE }
