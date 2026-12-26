package ma.parknet.server.model;

/**
 * Statut d'un parking (README, partie 3).
 * Priorité d'affichage : INACTIF > COMPLET > ALERTE_SEUIL > EN_LIGNE.
 */
public enum ParkingStatus { EN_LIGNE, COMPLET, ALERTE_SEUIL, INACTIF }
