package ch.chhex.blickwinkel.category;

import java.util.List;
import java.util.Map;

/**
 * Ordnet Stories einer Rubrik zu und erkennt sensible Themen (Strategie-Pattern, analog zu
 * {@code ArticleJudge}). Umsetzung: {@link LlmCategorizer} mit wählbarem Anbieter.
 */
public interface StoryCategorizer {

    /** Kurzname, wird in story_category.categorizer gespeichert, z.B. «anthropic». */
    String id();

    /** Modell und Einstellungen; ändert sich das, wird neu kategorisiert. */
    String version();

    boolean available();

    /**
     * @return Kategorie pro Story-ID; fehlt eine Story, bleibt sie offen und kommt im nächsten Lauf
     * @throws CategorizerException wenn der Anbieter nicht liefert
     */
    Result categorize(List<StoryText> stories);

    record Result(Map<Long, StoryCategory> categories, long inputTokens, long outputTokens, double costUsd) {

        public Result {
            categories = Map.copyOf(categories);
        }
    }
}
