package ch.chhex.blickwinkel.story;

import java.time.Duration;

/**
 * Trend: Stories, zu denen gerade neue Stimmen dazukommen, also Quellen, deren erster eigener
 * (nicht übernommener) Artikel in der Story innerhalb von {@link #WINDOW} erschienen ist.
 * Bewusst Stimmen statt Artikel: Vielschreiber-Updates und Agenturkopien lassen eine Story
 * sonst «trenden». Bezieht sich immer auf jetzt; vorläufige Werte, an Daten zu kalibrieren.
 */
public final class Trend {

    public static final Duration WINDOW = Duration.ofHours(3);

    /** Ab so vielen neuen Stimmen im Fenster erscheint die Markierung «▲ +N in 3 h». */
    public static final int MIN_NEW_VOICES = 2;

    private Trend() {
    }

    /** Für die Anzeige, z.B. «3 h». */
    public static String windowLabel() {
        return WINDOW.toHours() + " h";
    }
}
