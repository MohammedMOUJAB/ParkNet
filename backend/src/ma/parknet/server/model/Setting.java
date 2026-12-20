package ma.parknet.server.model;

import java.io.Serializable;

/**
 * Un réglage du serveur modifiable par l'administrateur (durée, seuil ou limite), avec ses bornes.
 * Objet immuable renvoyé par SettingsService : le front peut construire l'écran de réglages à partir de la liste.
 */
public class Setting implements Serializable {
    private static final long serialVersionUID = 1L;

    private final String key;           // clé, identique à celle de server.properties
    private final String description;   // rôle du réglage, en français, affichable tel quel
    private final String unit;          // "%", "s", "ms", "min", "h", "caractères", "places", "lignes"...
    private final int value;            // valeur actuelle
    private final int defaultValue;     // valeur de server.properties (ou du code si la clé y manque)
    private final int min;
    private final int max;
    private final boolean advanced;     // réglage technique : à ranger dans une section « Avancé »

    public Setting(String key, String description, String unit, int value, int defaultValue,
                   int min, int max, boolean advanced) {
        this.key = key;
        this.description = description;
        this.unit = unit;
        this.value = value;
        this.defaultValue = defaultValue;
        this.min = min;
        this.max = max;
        this.advanced = advanced;
    }

    public String key() { return key; }
    public String description() { return description; }
    public String unit() { return unit; }
    public int value() { return value; }
    public int defaultValue() { return defaultValue; }
    public int min() { return min; }
    public int max() { return max; }
    public boolean advanced() { return advanced; }
}
