package ch.chhex.blickwinkel.scoring;

import java.util.List;

import ch.chhex.blickwinkel.scoring.ArticleScorer.ClickbaitLevel;
import ch.chhex.blickwinkel.scoring.ArticleScorer.ToneLevel;

/**
 * Urteil eines Gutachters über einen Artikel. Felder, die der Gutachter nicht liefern kann
 * (siehe {@link ArticleJudge#criteria()}), sind null und werden als «–» angezeigt, nie als «nein».
 *
 * @param supported   false: der Gutachter kann diesen Artikel nicht beurteilen (z.B. Sprache)
 * @param objectivity 1 (sehr einseitig) bis 5 (sachlich und ausgewogen)
 */
public record Judgement(long articleId, boolean supported, ClickbaitLevel clickbait, ToneLevel tone,
        Integer objectivity, Boolean opinionAsNews, Boolean oneSided, int framingLeft, int framingRight,
        List<String> reasons) {

    public Judgement {
        reasons = reasons == null ? List.of() : List.copyOf(reasons);
    }

    public static Judgement unsupported(long articleId) {
        return new Judgement(articleId, false, null, null, null, null, null, 0, 0, List.of());
    }

    public String clickbaitLabel() {
        return clickbait == null ? "–" : switch (clickbait) {
            case KEIN -> "kein Clickbait";
            case LEICHT -> "leicht Clickbait";
            case CLICKBAIT -> "Clickbait";
        };
    }

    public String toneLabel() {
        return tone == null ? "–" : switch (tone) {
            case SACHLICH -> "sachlich";
            case GEFAERBT -> "gefärbt";
            case WERTEND -> "wertend";
        };
    }

    public String opinionAsNewsLabel() {
        return yesNo(opinionAsNews);
    }

    public String oneSidedLabel() {
        return yesNo(oneSided);
    }

    /** «ja», «nein» oder «–» (kann dieser Gutachter nicht). */
    static String yesNo(Boolean b) {
        return b == null ? "–" : b ? "ja" : "nein";
    }
}
