package ch.chhex.blickwinkel.scoring;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Sprachanalyse, Stufe 1: bewertet Titel und Teaser eines Artikels nach den Regeln aus
 * language-rules.yml. Reine Textsuche, deterministisch, mit Begründung für jede Punktzahl.
 *
 * <p>Clickbait nur im Titel (dort wirkt er), Tonalität in Titel und Teaser, Meinungsmarker nur
 * im Titel (im Teaser stehen sie oft in Zitaten). Grenzen: kein Verständnis von Zitaten oder
 * Ironie; wenig Text, aussagekräftig vor allem pro Quelle über die Zeit.</p>
 */
public final class ArticleScorer {

    public enum ClickbaitLevel { KEIN, LEICHT, CLICKBAIT }

    public enum ToneLevel { SACHLICH, GEFAERBT, WERTEND }

    /** {@code supported} false: keine Regeln für die Sprache, alle Werte leer. */
    public record Score(boolean supported, int clickbaitPoints, ClickbaitLevel clickbait, int tonePoints,
            ToneLevel tone, int framingLeft, int framingRight, List<String> reasons) {

        public static Score unsupported() {
            return new Score(false, 0, null, 0, null, 0, 0, List.of());
        }
    }

    /** Ab hier «Clickbait» bzw. «wertend»; darunter ab 1 «leicht» bzw. «gefärbt». */
    static final int CLICKBAIT_FROM = 3;
    static final int WERTEND_FROM = 2;

    /** Zahl am Titelanfang wie «7 Gründe», nicht aber eine Jahreszahl («2026: …»). */
    private static final Pattern LIST_START = Pattern.compile("^\\d{1,2}\\s+\\p{L}");
    /** Ein einzelnes Wort in Ironie-Anführungszeichen, z.B. «‹Experten›» oder "Experten". */
    private static final Pattern SCARE_QUOTES = Pattern.compile("[‹«\"“„'][\\p{L}-]{3,}[›»\"”“']");

    private final LanguageRules rules;

    public ArticleScorer(LanguageRules rules) {
        this.rules = rules;
    }

    public String rulesVersion() {
        return rules.version();
    }

    public Score score(String title, String teaser, String language) {
        LanguageRules.Rules r = rules.forLanguage(language);
        if (r == null) {
            return Score.unsupported();
        }
        String rawTitle = title == null ? "" : title.strip();
        String t = TextNorm.normalize(title);
        String all = t + " \n " + TextNorm.normalize(teaser);
        List<String> reasons = new ArrayList<>();

        int clickbait = 0;
        for (Term term : r.clickbaitPhrases()) {
            if (term.in(t)) {
                clickbait += 2;
                reasons.add("Clickbait: «" + term.display() + "»");
            }
        }
        for (Term term : r.clickbaitTriggers()) {
            if (term.in(t)) {
                clickbait += 1;
                reasons.add("Clickbait: «" + term.display() + "»");
            }
        }
        if (rawTitle.contains("!")) {
            clickbait += 1;
            reasons.add("Clickbait: Ausrufezeichen");
        }
        if (rawTitle.endsWith("?")) {
            clickbait += 1;
            reasons.add("Clickbait: Frage als Titel");
        }
        if (LIST_START.matcher(rawTitle).find()) {
            clickbait += 1;
            reasons.add("Clickbait: Zahl am Anfang");
        }

        int tone = 0;
        for (Term term : r.evaluative()) {
            if (term.in(all)) {
                tone += 1;
                reasons.add("wertend: «" + term.display() + "»");
            }
        }
        for (Term term : r.opinion()) {
            if (term.in(t)) {
                tone += 1;
                reasons.add("Meinung: «" + term.display() + "»");
            }
        }
        if (SCARE_QUOTES.matcher(rawTitle).find() && !rawTitle.matches("^[«\"„“].*[»\"”“]$")) {
            tone += 1;
            reasons.add("Meinung: Wort in Anführungszeichen");
        }

        int left = 0;
        int right = 0;
        for (LanguageRules.Framing f : r.framing()) {
            for (Term term : f.left()) {
                if (term.in(all)) {
                    left++;
                    reasons.add("Wortwahl links codiert: «" + term.display() + "»");
                }
            }
            for (Term term : f.right()) {
                if (term.in(all)) {
                    right++;
                    reasons.add("Wortwahl rechts codiert: «" + term.display() + "»");
                }
            }
        }

        return new Score(true, clickbait, clickbaitLevel(clickbait), tone, toneLevel(tone), left, right,
                List.copyOf(reasons));
    }

    static ClickbaitLevel clickbaitLevel(int points) {
        return points >= CLICKBAIT_FROM ? ClickbaitLevel.CLICKBAIT
                : points > 0 ? ClickbaitLevel.LEICHT : ClickbaitLevel.KEIN;
    }

    static ToneLevel toneLevel(int points) {
        return points >= WERTEND_FROM ? ToneLevel.WERTEND
                : points > 0 ? ToneLevel.GEFAERBT : ToneLevel.SACHLICH;
    }
}
