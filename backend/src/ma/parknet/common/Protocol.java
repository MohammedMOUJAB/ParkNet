package ma.parknet.common;

/**
 * Constantes du protocole Agent <-> Serveur. Personne n'écrit ces valeurs en dur :
 * une faute de frappe dans une chaîne ne casse pas la compilation, une faute dans une constante, si.
 */
public final class Protocol {
    private Protocol() {}

    public static final char STATE_FREE = 'F';
    public static final char STATE_OCCUPIED = 'O';
    public static final char STATE_RESERVED = 'R';
    public static final char STATE_IN_USE = 'U';

    public static final String TYPE_REGISTER = "REGISTER";
    public static final String TYPE_REGISTERED = "REGISTERED";
    public static final String TYPE_REJECTED = "REJECTED";
    public static final String TYPE_EVENT = "EVENT";
    public static final String TYPE_SET_PLACE = "SET_PLACE";
    public static final String TYPE_ACK = "ACK";
    public static final String TYPE_CONTROL = "CONTROL";

    public static final String ACTION_RESERVE = "RESERVE";
    public static final String ACTION_CHECK_IN = "CHECK_IN";
    public static final String ACTION_FREE = "FREE";

    public static final String EVENT_ENTRY = "ENTRY";
    public static final String EVENT_EXIT = "EXIT";
    public static final String EVENT_FULL = "FULL";
    public static final String EVENT_SPACE_AVAILABLE = "SPACE_AVAILABLE";
    public static final String EVENT_ANOMALY = "ANOMALY";

    public static final String CONTROL_OUTAGE = "OUTAGE";
    public static final String CONTROL_ANOMALY = "ANOMALY";
    public static final String CONTROL_FILL = "FILL";
    public static final String CONTROL_EMPTY = "EMPTY";
    public static final String CONTROL_AUTO = "AUTO";
}
