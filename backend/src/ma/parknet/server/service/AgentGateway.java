package ma.parknet.server.service;

/** Canal vers les agents (implémenté par le serveur TCP). Découple la logique métier du réseau. */
public interface AgentGateway {
    /** Envoie un ordre sur une place et attend l'accusé de réception de l'agent. */
    void setPlace(String parkingId, String action, int place) throws ServiceException;

    /** Envoie une commande de simulation (panne, anomalie, remplir...). */
    void control(String parkingId, String action, int seconds) throws ServiceException;
}
