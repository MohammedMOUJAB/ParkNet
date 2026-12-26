package ma.parknet.server.model;

/** Type d'une ligne d'historique ; un type d'alerte en est un sous-ensemble (README, partie 3). */
public enum HistoryType {
    ENTREE, SORTIE, RESERVATION, ARRIVEE, ANNULATION, LIBERATION, EXPIRATION,
    ALERTE_SEUIL, ALERTE_SEUIL_LEVEE, SEUIL_MODIFIE, COMPLET, PLACES_DISPONIBLES,
    ANOMALIE, AGENT_INACTIF, AGENT_RECONNECTE, CONNEXION,
    /** Modification d'un réglage par l'administrateur (autre que le seuil, qui garde SEUIL_MODIFIE). */
    PARAMETRE_MODIFIE
}
