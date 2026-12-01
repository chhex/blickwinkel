package ch.chhex.blickwinkel.source;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import ch.chhex.blickwinkel.category.CategoryPolicy;
import ch.chhex.blickwinkel.config.BlickwinkelProperties;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/** Betriebssicht: Zustand der Feeds und der Pipeline. */
@Service
public class SourceStatusService {

    public record FeedStatus(String code, String name, String country, String section, String url,
            OffsetDateTime lastFetchedAt, String lastError, long articlesTotal, long articles24h) {
    }

    public record SourceOption(String code, String name) {
    }

    /**
     * Eigenleistung einer Quelle: Anteil Artikel ohne Übernahme (article.copy_of).
     * Als Übernahme gilt der spätere von zwei fast gleichen Titeln; bei Agenturmeldungen
     * gilt deshalb, wer zuerst publiziert, als Original.
     */
    public record OwnShare(String code, String name, long total, long own) {

        /** Prozent, ganzzahlig gerundet; 0 bei keinen Artikeln. */
        public int percent() {
            return total == 0 ? 0 : (int) Math.round(100.0 * own / total);
        }
    }

    /** Artikelzahlen pro Feed: gezählt beim Feed, über den ein Artikel zuerst kam. */
    private static final String SELECT_FEEDS = """
            select s.code, s.name, s.country, s.section::text as section, f.url,
                   f.last_fetched_at, f.last_error,
                   count(a.id) as articles_total,
                   count(a.id) filter (where a.fetched_at >= now() - interval '24 hours') as articles_24h
            from source s
            join source_feed f on f.source_id = s.id
            left join article a on a.feed_id = f.id
            where s.active
              and f.active
            group by s.code, s.name, s.country, s.section, f.id, f.url, f.last_fetched_at, f.last_error
            order by s.country, s.name, f.id
            """;

    /**
     * Sprachanalyse pro Quelle (article_score). {@code scored}: Artikel mit Regeln für ihre
     * Sprache; 0 heisst «nicht bewertet» (z.B. Französisch). Anteile beziehen sich darauf.
     */
    public record LanguageStats(String code, String name, String section, long scored, long clickbait,
            long colored, long wertend, long framingLeft, long framingRight) {

        public int clickbaitPercent() {
            return percent(clickbait);
        }

        public int coloredPercent() {
            return percent(colored);
        }

        public int wertendPercent() {
            return percent(wertend);
        }

        private int percent(long n) {
            return scored == 0 ? 0 : (int) Math.round(100.0 * n / scored);
        }
    }

    /** Meiste Clickbait zuerst; nicht bewertete Quellen am Schluss. */
    private static final String SELECT_LANGUAGE_STATS = """
            select s.code, s.name, s.section::text as section,
                   count(*) filter (where sc.supported)                          as scored,
                   count(*) filter (where sc.clickbait_level = 'CLICKBAIT')      as clickbait,
                   count(*) filter (where sc.tone_level in ('GEFAERBT', 'WERTEND')) as colored,
                   count(*) filter (where sc.tone_level = 'WERTEND')            as wertend,
                   coalesce(sum(sc.framing_left), 0)                            as framing_left,
                   coalesce(sum(sc.framing_right), 0)                           as framing_right
            from source s
            join article a        on a.source_id = s.id
            join article_score sc on sc.article_id = a.id and sc.judge = 'regeln'
            left join story_category cat on cat.story_id = a.story_id
            where s.active
              and coalesce(a.published_at, a.fetched_at) >= now() - cast(:days || ' days' as interval)
              -- nur Rubriken mit Sprachanalyse; nicht kategorisierte Stories zählen wie bisher
              and (cat.story_id is null
                   or (cat.rubric = any(string_to_array(:judgedRubrics, ',')) and not cat.sensitive))
            group by s.code, s.name, s.section
            order by count(*) filter (where sc.supported) = 0,
                     count(*) filter (where sc.clickbait_level = 'CLICKBAIT')::numeric
                         / greatest(count(*) filter (where sc.supported), 1) desc,
                     s.name
            """;

    /** Nur geclusterte Artikel: erst dann steht fest, ob sie eine Übernahme sind. */
    private static final String SELECT_OWN_SHARE = """
            select s.code, s.name,
                   count(a.id) as total,
                   count(a.id) filter (where a.copy_of is null) as own
            from source s
            join article a on a.source_id = s.id
            where s.active
              and a.status = 'CLUSTERED'
              and coalesce(a.published_at, a.fetched_at) >= now() - cast(:days || ' days' as interval)
            group by s.code, s.name
            order by count(a.id) filter (where a.copy_of is null)::numeric / count(a.id), s.name
            """;

    private static final String SELECT_PIPELINE = """
            select status::text as status, count(*) as anzahl
            from article
            group by status
            """;

    private static final String SELECT_SOURCES = """
            select code, name
            from source
            where active
            order by name
            """;

    /** Reihenfolge der Pipeline, damit die Anzeige stabil ist. */
    private static final List<String> STATUS_ORDER = List.of("NEW", "EMBEDDED", "CLUSTERED", "FAILED");

    private final JdbcClient jdbc;
    private final CategoryPolicy policy;

    public SourceStatusService(JdbcClient jdbc, BlickwinkelProperties props) {
        this.jdbc = jdbc;
        this.policy = CategoryPolicy.of(props.categorizer() == null ? null : props.categorizer().judgedRubrics());
    }

    public List<FeedStatus> feeds() {
        return jdbc.sql(SELECT_FEEDS)
                .query((rs, n) -> new FeedStatus(
                        rs.getString("code"),
                        rs.getString("name"),
                        rs.getString("country"),
                        rs.getString("section"),
                        rs.getString("url"),
                        rs.getObject("last_fetched_at", OffsetDateTime.class),
                        rs.getString("last_error"),
                        rs.getLong("articles_total"),
                        rs.getLong("articles_24h")))
                .list();
    }

    /** Anzahl Artikel pro Status, immer alle Status in fester Reihenfolge (fehlende = 0). */
    public Map<String, Long> pipeline() {
        Map<String, Long> counts = new LinkedHashMap<>();
        STATUS_ORDER.forEach(s -> counts.put(s, 0L));
        jdbc.sql(SELECT_PIPELINE)
                .query((rs, n) -> Map.entry(rs.getString("status"), rs.getLong("anzahl")))
                .list()
                .forEach(e -> counts.put(e.getKey(), e.getValue()));
        return counts;
    }

    /** Sprachanalyse der letzten {@code days} Tage pro Quelle. */
    public List<LanguageStats> languageStats(int days) {
        return jdbc.sql(SELECT_LANGUAGE_STATS)
                .param("days", days)
                .param("judgedRubrics", policy.judgedCodes())
                .query((rs, n) -> new LanguageStats(
                        rs.getString("code"),
                        rs.getString("name"),
                        rs.getString("section"),
                        rs.getLong("scored"),
                        rs.getLong("clickbait"),
                        rs.getLong("colored"),
                        rs.getLong("wertend"),
                        rs.getLong("framing_left"),
                        rs.getLong("framing_right")))
                .list();
    }

    /** Eigenleistung der letzten {@code days} Tage, tiefste zuerst. */
    public List<OwnShare> ownShare(int days) {
        return jdbc.sql(SELECT_OWN_SHARE)
                .param("days", days)
                .query((rs, n) -> new OwnShare(
                        rs.getString("code"),
                        rs.getString("name"),
                        rs.getLong("total"),
                        rs.getLong("own")))
                .list();
    }

    public List<SourceOption> activeSources() {
        return jdbc.sql(SELECT_SOURCES)
                .query((rs, n) -> new SourceOption(rs.getString("code"), rs.getString("name")))
                .list();
    }
}
