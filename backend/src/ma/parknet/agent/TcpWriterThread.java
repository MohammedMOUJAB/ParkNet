package ma.parknet.agent;

import java.util.Map;

/**
 * Thread « tcp-writer » : consomme EventOutbox et envoie chaque événement au serveur par TCP.
 * Un événement reste en tête de file tant que l'envoi n'a pas réussi : rien n'est perdu pendant une coupure,
 * il part à la reconnexion. Ce thread est séparé de tcp-reader pour qu'une écriture lente ne bloque pas la lecture des ordres.
 */
public class TcpWriterThread implements Runnable {
    private static final int RETRY_DELAY_MS = 300;

    private final AgentState state;
    private final EventOutbox outbox;
    private final TcpLink link;

    public TcpWriterThread(AgentState state, EventOutbox outbox, TcpLink link) {
        this.state = state;
        this.outbox = outbox;
        this.link = link;
    }

    @Override
    public void run() {
        try {
            while (state.isRunning()) {
                Map<String, Object> head = outbox.awaitHead();
                link.awaitReady();
                if (link.send(head)) outbox.removeIfHead(head);
                else if (!state.pause(RETRY_DELAY_MS)) return;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
