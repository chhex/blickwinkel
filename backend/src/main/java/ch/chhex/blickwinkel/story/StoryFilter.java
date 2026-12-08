package ch.chhex.blickwinkel.story;

import java.time.OffsetDateTime;
import java.util.EnumSet;
import java.util.Set;
import java.util.stream.Collectors;

import ch.chhex.blickwinkel.category.Rubric;
import ch.chhex.blickwinkel.source.Region;

/**
 * Filter der Story-Übersicht.
 *
 * @param from       Beginn des Zeitraums; eine Story zählt, wenn sich ihr Zeitraum mit [from, to] überschneidet
 * @param to         Ende des Zeitraums
 * @param minVoices  Mindestanzahl Stimmen (Quellen mit eigenem, nicht übernommenem Artikel)
 * @param query      Suchbegriffe (durch Leerzeichen getrennt, alle müssen vorkommen) oder null
 * @param sort       Sortierung
 * @param limit      Höchstzahl Stories
 * @param rubrics    nur Stories dieser Rubriken; leer = alle (auch nicht kategorisierte)
 * @param region     nur Stories, an denen Quellen aus dieser Region beteiligt sind; null = alle
 * @param trendOnly  nur Stories im Trend (mindestens {@link Trend#MIN_NEW_VOICES} neue Stimmen)
 */
public record StoryFilter(OffsetDateTime from, OffsetDateTime to, int minVoices, String query,
        StorySort sort, int limit, Set<Rubric> rubrics, Region region, boolean trendOnly) {

    public StoryFilter {
        if (from == null || to == null) {
            throw new IllegalArgumentException("Zeitraum unvollständig");
        }
        query = normalizeQuery(query);
        sort = sort == null ? StorySort.NEU : sort;
        rubrics = rubrics == null || rubrics.isEmpty() ? Set.of() : Set.copyOf(EnumSet.copyOf(rubrics));
    }

    /** Ohne Region und Trend-Filter. */
    public StoryFilter(OffsetDateTime from, OffsetDateTime to, int minVoices, String query, StorySort sort,
            int limit, Set<Rubric> rubrics) {
        this(from, to, minVoices, query, sort, limit, rubrics, null, false);
    }

    /** Ohne Rubrik-, Region- und Trend-Filter. */
    public StoryFilter(OffsetDateTime from, OffsetDateTime to, int minVoices, String query, StorySort sort,
            int limit) {
        this(from, to, minVoices, query, sort, limit, Set.of());
    }

    /** Für SQL: Länder der Region mit Komma getrennt, oder null ohne Filter. */
    String regionCountries() {
        return region == null ? null : region.countryList();
    }

    /** Für SQL: Codes mit Komma getrennt, oder null ohne Filter. */
    String rubricCodes() {
        return rubrics.isEmpty() ? null
                : rubrics.stream().map(Rubric::code).sorted().collect(Collectors.joining(","));
    }

    /** Leer wird null; mehrfache Leerzeichen werden eines. */
    static String normalizeQuery(String q) {
        if (q == null) {
            return null;
        }
        String t = q.trim().replaceAll("\\s+", " ");
        return t.isEmpty() ? null : t;
    }

    /**
     * Für LIKE: Die Platzhalter {@code %} und {@code _} und der Escape-Backslash aus
     * der Benutzereingabe werden wörtlich genommen.
     */
    static String escapeLike(String s) {
        return s.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    String likeQuery() {
        return query == null ? null : escapeLike(query);
    }
}
