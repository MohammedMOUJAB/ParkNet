package ma.parknet.agent;

/**
 * État partagé entre les threads de l'agent. Chaque champ est écrit par un thread et lu par un autre
 * (console ou lecteur TCP écrivent, simulation et envoi UDP lisent) : volatile garantit que la lecture voit la dernière valeur.
 */
public class AgentState {
    /** Cible > 1 : la simulation sature le parking. */
    private static final double TARGET_FILL = 1.2;
    private static final double TARGET_EMPTY = 0.15;

    private final double defaultTarget;
    private volatile boolean running = true;
    private volatile long outageUntil = 0;
    private volatile String session = null;
    private volatile double target;

    public AgentState(double defaultTarget) {
        this.defaultTarget = defaultTarget;
        this.target = defaultTarget;
    }

    public boolean isRunning() { return running; }

    public void stop() { running = false; }

    public String getSession() { return session; }

    public void setSession(String session) { this.session = session; }

    public double getTarget() { return target; }

    public void fillTarget() { target = TARGET_FILL; }

    public void emptyTarget() { target = TARGET_EMPTY; }

    public void resetTarget() { target = defaultTarget; }

    public void startOutage(int seconds) { outageUntil = System.currentTimeMillis() + seconds * 1000L; }

    public long outageRemainingMs() { return Math.max(0, outageUntil - System.currentTimeMillis()); }

    public boolean isInOutage() { return outageRemainingMs() > 0; }

    /**
     * Dort sans bloquer l'arrêt : interrupt() réveille le thread tout de suite.
     * @return false si l'agent doit s'arrêter (arrêt demandé ou thread interrompu)
     */
    public boolean pause(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
        return running;
    }
}
