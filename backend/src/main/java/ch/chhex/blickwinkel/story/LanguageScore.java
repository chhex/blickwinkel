package ch.chhex.blickwinkel.story;

import java.util.List;

/**
 * Sprachanalyse eines Artikels für die Anzeige (Tabelle article_score). Null-Werte bei
 * Clickbait und Ton heissen «nicht bewertet» (Sprache ohne Regeln, oder noch nicht gelaufen).
 *
 * @param clickbait KEIN, LEICHT, CLICKBAIT
 * @param tone      SACHLICH, GEFAERBT, WERTEND
 * @param reasons   eine Begründung pro Eintrag, z.B. «wertend: «skandal…»»
 */
public record LanguageScore(boolean supported, String clickbait, String tone, int framingLeft, int framingRight,
        List<String> reasons) {

    public static final LanguageScore NONE = new LanguageScore(false, null, null, 0, 0, List.of());

    public LanguageScore {
        reasons = reasons == null ? List.of() : List.copyOf(reasons);
    }

    public static LanguageScore of(Boolean supported, String clickbait, String tone, int left, int right,
            String reasons) {
        if (supported == null) {
            return NONE;
        }
        return new LanguageScore(supported, clickbait, tone, left, right,
                reasons == null || reasons.isBlank() ? List.of() : List.of(reasons.split("\n")));
    }

    public boolean clickbaitShown() {
        return "LEICHT".equals(clickbait) || "CLICKBAIT".equals(clickbait);
    }

    public boolean toneShown() {
        return "GEFAERBT".equals(tone) || "WERTEND".equals(tone);
    }

    public String clickbaitLabel() {
        return "CLICKBAIT".equals(clickbait) ? "Clickbait" : "leicht Clickbait";
    }

    public String toneLabel() {
        return "WERTEND".equals(tone) ? "wertend" : "gefärbt";
    }

    /** Begründungen, die mit {@code prefix} beginnen, als Tooltip-Text. */
    public String reasonsFor(String prefix) {
        return String.join(" · ", reasons.stream().filter(r -> r.startsWith(prefix)).toList());
    }
}
