package ch.chhex.blickwinkel.story;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

import ch.chhex.blickwinkel.source.Lean;

/**
 * Verteilung der Stimmen einer Story nach Ausrichtung ihrer Quelle. Gezählt werden Stimmen
 * (Quellen mit eigenem, nicht übernommenem Artikel), nicht Artikel: Vielschreiber und
 * Agenturkopien verzerren so nicht.
 *
 * <p><b>Tendenz</b> statt «Blindspot»: Eine Schieflage kann Schweigen sein, aber ebenso
 * auffällig viel Berichterstattung einer Seite. Markiert wird, wenn mindestens
 * {@link #MIN_VOICES} Stimmen eine Richtung haben und mindestens {@link #MIN_SHARE} davon auf
 * einer Seite der Mitte liegen. Beide Werte sind vorläufig und an echten Daten zu kalibrieren.
 * Die Verteilung hängt auch von der Quellenauswahl ab, nicht nur von den Medien.</p>
 *
 * @param keine      Stimmen ohne Richtung (Staatsmedien, Parteigeld, Besitzerinteressen)
 * @param unbekannt  Stimmen von Quellen, die noch nicht eingeordnet sind
 */
public record LeanDistribution(int links, int mitteLinks, int mitte, int mitteRechts, int rechts,
        int keine, int unbekannt) {

    public static final int MIN_VOICES = 3;
    public static final double MIN_SHARE = 2.0 / 3.0;

    public static final LeanDistribution EMPTY = new LeanDistribution(0, 0, 0, 0, 0, 0, 0);

    /**
     * Ein Abschnitt des Balkens; {@code distance} = Abstand zur Mitte (0–2). {@code percent} ist
     * der Anteil an allen Stimmen mit Richtung; im divergierenden Balken zugleich die Breite
     * innerhalb der Balkenhälfte. {@code labeled}: Beschriftung zeigen (bei der geteilten
     * Mitte nur auf einer Hälfte).
     */
    public record Segment(String code, String label, String shortLabel, int count, double percent, int distance,
            boolean labeled) {
    }

    /** Code für URL und Filter, z.B. «mitte-links». */
    static String code(Lean lean) {
        return lean.name().toLowerCase(java.util.Locale.ROOT).replace('_', '-');
    }

    /** Aus den Ausrichtungen der Stimmen (null = nicht eingeordnet). */
    public static LeanDistribution of(Collection<Lean> leans) {
        int[] n = new int[7];
        for (Lean l : leans) {
            n[l == null ? 6 : l.ordinal()]++;
        }
        return new LeanDistribution(n[0], n[1], n[2], n[3], n[4], n[5], n[6]);
    }

    /** Stimmen mit Richtung, links bis rechts. */
    public int directional() {
        return links + mitteLinks + mitte + mitteRechts + rechts;
    }

    public int left() {
        return links + mitteLinks;
    }

    public int right() {
        return mitteRechts + rechts;
    }

    /** «links», «rechts» oder null. */
    public String tendency() {
        int total = directional();
        if (total < MIN_VOICES) {
            return null;
        }
        if (left() >= MIN_SHARE * total) {
            return "links";
        }
        if (right() >= MIN_SHARE * total) {
            return "rechts";
        }
        return null;
    }

    /** Nur Abschnitte mit Stimmen, in fester Reihenfolge links → rechts. */
    public List<Segment> segments() {
        int total = directional();
        List<Segment> result = new ArrayList<>(5);
        if (total == 0) {
            return result;
        }
        add(result, Lean.LINKS, links, total, 2);
        add(result, Lean.MITTE_LINKS, mitteLinks, total, 1);
        add(result, Lean.MITTE, mitte, total, 0);
        add(result, Lean.MITTE_RECHTS, mitteRechts, total, 1);
        add(result, Lean.RECHTS, rechts, total, 2);
        return result;
    }

    /**
     * Linke Hälfte des divergierenden Balkens, von aussen zur Mitte: links, mitte-links und
     * die halbe Mitte. Gefüllt ist sie zum Anteil der Stimmen links der Mitte (plus halbe Mitte).
     * So zeigt die Position die Richtung, auch wenn nur eine Seite Stimmen hat.
     */
    public List<Segment> leftHalf() {
        int total = directional();
        List<Segment> result = new ArrayList<>(3);
        if (total == 0) {
            return result;
        }
        add(result, Lean.LINKS, links, total, 2);
        add(result, Lean.MITTE_LINKS, mitteLinks, total, 1);
        if (mitte > 0) {
            result.add(new Segment(code(Lean.MITTE), Lean.MITTE.label(), Lean.MITTE.shortLabel(), mitte, 50.0 * mitte / total, 0, true));
        }
        return result;
    }

    /** Rechte Hälfte, von der Mitte nach aussen: halbe Mitte (ohne Beschriftung), mitte-rechts, rechts. */
    public List<Segment> rightHalf() {
        int total = directional();
        List<Segment> result = new ArrayList<>(3);
        if (total == 0) {
            return result;
        }
        if (mitte > 0) {
            result.add(new Segment(code(Lean.MITTE), Lean.MITTE.label(), Lean.MITTE.shortLabel(), mitte, 50.0 * mitte / total, 0, false));
        }
        add(result, Lean.MITTE_RECHTS, mitteRechts, total, 1);
        add(result, Lean.RECHTS, rechts, total, 2);
        return result;
    }

    private static void add(List<Segment> list, Lean lean, int count, int total, int distance) {
        if (count > 0) {
            list.add(new Segment(code(lean), lean.label(), lean.shortLabel(), count, 100.0 * count / total, distance, true));
        }
    }

    /** Für den Tooltip, z.B. «Stimmen: 2 links, 1 mitte · 1 ohne Richtung». */
    public String describe() {
        List<String> parts = new ArrayList<>();
        for (Segment s : segments()) {
            parts.add(s.count() + " " + s.label());
        }
        String text = parts.isEmpty() ? "keine Stimmen mit Richtung" : "Stimmen: " + String.join(", ", parts);
        if (keine > 0) {
            text += " · " + keine + " ohne Richtung";
        }
        if (unbekannt > 0) {
            text += " · " + unbekannt + " nicht eingeordnet";
        }
        return text;
    }
}
