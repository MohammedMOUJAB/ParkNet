package ma.parknet.server.service;

/**
 * Canal vers les agents, implémenté par TcpServer.
 * Découple la logique métier du réseau.
 * Appelé par ReservationService (threads RMI et REST).
 */
public interface AgentGateway {
    /** Envoie un ordre sur une place et attend l'accusé de réception de l'agent (agent.ack.timeout.ms, 3 s par défaut). */
    void sendPlaceOrder(String parkingId, String action, int place) throws ServiceException;

    /** Envoie une commande de simulation (panne, anomalie, remplir...). */
    void sendControl(String parkingId, String action, int seconds) throws ServiceException;
}
