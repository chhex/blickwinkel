package ch.chhex.blickwinkel.ui;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import ch.chhex.blickwinkel.category.Rubric;

/**
 * Lasche der Story-Übersicht: «Im Trend» (Startseite), eine Rubrik oder «Alle». Steht als
 * {@code rubrik} in der URL, z.B. {@code /stories?rubrik=politik}.
 *
 * @param rubric nur Stories dieser Rubrik; null bei «Im Trend» und «Alle»
 * @param trend  nur Stories im Trend
 */
public record StoryTab(String code, String label, Rubric rubric, boolean trend) {

    static final StoryTab TREND = new StoryTab("trend", "Im Trend", null, true);
    static final StoryTab ALLE = new StoryTab("alle", "Alle", null, false);

    /** Rubriken mit Sprachanalyse zuerst, dann Sport, Kultur, Vermischtes. */
    static final List<Rubric> ORDER = List.of(Rubric.POLITIK, Rubric.WIRTSCHAFT, Rubric.GESELLSCHAFT,
            Rubric.WISSENSCHAFT, Rubric.UNGLUECK, Rubric.SPORT, Rubric.KULTUR, Rubric.VERMISCHTES);

    /** Kurz, damit alle Laschen auf eine Zeile passen; die volle Bezeichnung steht im Tooltip. */
    static StoryTab of(Rubric r) {
        String shortLabel = switch (r) {
            case WISSENSCHAFT -> "Wissenschaft";
            case UNGLUECK -> "Unglück";
            default -> r.label();
        };
        return new StoryTab(r.code(), shortLabel, r, false);
    }

    /** Tooltip der Lasche. */
    public String title() {
        if (trend) {
            return "Stories, bei denen in den letzten Stunden mehrere Redaktionen neu eingestiegen sind";
        }
        return rubric == null ? "Alle Stories" : rubric.label();
    }

    /** Aus der URL; leer oder unbekannt = «Im Trend». */
    static StoryTab fromCode(String code) {
        if (code == null || code.isBlank()) {
            return TREND;
        }
        String c = code.trim().toLowerCase(Locale.ROOT);
        if (c.equals(ALLE.code)) {
            return ALLE;
        }
        return Rubric.fromCode(c).map(StoryTab::of).orElse(TREND);
    }

    /** Laschen in Anzeige-Reihenfolge; Rubriken nur, wenn kategorisiert wird. */
    static List<StoryTab> all(boolean withRubrics) {
        List<StoryTab> tabs = new ArrayList<>();
        tabs.add(TREND);
        if (withRubrics) {
            ORDER.forEach(r -> tabs.add(of(r)));
        }
        tabs.add(ALLE);
        return tabs;
    }
}
