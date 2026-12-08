package ch.chhex.blickwinkel.story;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import ch.chhex.blickwinkel.category.CategoryPolicy;
import ch.chhex.blickwinkel.category.StoryCategory;
import ch.chhex.blickwinkel.config.BlickwinkelProperties;

/**
 * Lesende Abfragen auf Stories. Wird von der REST-API und vom UI benutzt, damit
 * ein späteres Frontend dieselbe Logik verwendet.
 *
 * <p>Story-Titel: Eine Story hat keinen eigenen Titel. Angezeigt wird der Titel des
 * Artikels, der dem Centroid am nächsten liegt, also der «typischste» Artikel.</p>
 */
@Service
public class StoryQueryService {

    public static final int MAX_LIMIT = 500;

    // --- Records für die REST-API (Form unverändert gegenüber vorher) ---------------

    public record ArticleView(String source, String title, String url, OffsetDateTime publishedAt, Float similarity) {
    }

    public record StoryView(long id, OffsetDateTime firstSeenAt, OffsetDateTime lastSeenAt, List<ArticleView> articles) {
    }

    // --- Records für das UI ---------------------------------------------------------

    /**
     * Eine Zeile der Story-Übersicht.
     *
     * @param titleArticleId der Artikel, dessen Titel die Story trägt (zum Übersetzen)
     * @param voiceCount     Quellen mit mindestens einem eigenen (nicht übernommenen) Artikel
     * @param sources        Codes aller beteiligten Quellen, nach Name sortiert
     * @param copyOnly       Codes der Quellen, die in dieser Story nur Übernommenes bringen
     * @param distribution   Stimmen nach Ausrichtung ihrer Quelle
     * @param newVoices      neue Stimmen im Trend-Fenster (siehe {@link Trend})
     * @param category       Rubrik und Sensibilität oder null (nicht kategorisiert)
     */
    public record StorySummary(long id, String title, long titleArticleId, String titleLanguage,
            OffsetDateTime firstSeenAt, OffsetDateTime lastSeenAt, int articleCount, int sourceCount,
            int voiceCount, List<String> sources, List<String> copyOnly, LeanDistribution distribution,
            int newVoices, StoryCategory category) {

        /** Ohne Kategorie. */
        public StorySummary(long id, String title, long titleArticleId, String titleLanguage,
                OffsetDateTime firstSeenAt, OffsetDateTime lastSeenAt, int articleCount, int sourceCount,
                int voiceCount, List<String> sources, List<String> copyOnly, LeanDistribution distribution,
                int newVoices) {
            this(id, title, titleArticleId, titleLanguage, firstSeenAt, lastSeenAt, articleCount, sourceCount,
                    voiceCount, sources, copyOnly, distribution, newVoices, null);
        }

        /** Genug neue Stimmen für die Markierung «▲ +N». */
        public boolean trending() {
            return newVoices >= Trend.MIN_NEW_VOICES;
        }
    }

    /**
     * Ein Artikel im Story-Detail. {@code publishedAt} ist die Erscheinungszeit laut Feed,
     * ersatzweise der Abrufzeitpunkt, damit jeder Artikel einen Platz in der Zeitfolge hat.
     */
    public record StoryArticle(long id, String sourceCode, String source, String section, String country,
            String language, String title, String teaser, String url, OffsetDateTime publishedAt,
            Float similarity, String copyOfSource, LanguageScore score) {

        /** Übernommen: (fast) gleicher Titel wie ein früherer Artikel von {@link #copyOfSource}. */
        public boolean copy() {
            return copyOfSource != null;
        }
    }

    /**
     * @param category       Rubrik und Sensibilität oder null
     * @param languageShown  Sprachanalyse anzeigen (siehe {@link CategoryPolicy})
     */
    public record StoryDetail(long id, String title, OffsetDateTime firstSeenAt, OffsetDateTime lastSeenAt,
            List<StoryArticle> articles, StoryCategory category, boolean languageShown) {

        /** Ohne Kategorie: Sprachanalyse sichtbar wie bisher. */
        public StoryDetail(long id, String title, OffsetDateTime firstSeenAt, OffsetDateTime lastSeenAt,
                List<StoryArticle> articles) {
            this(id, title, firstSeenAt, lastSeenAt, articles, null, true);
        }
    }

    /** Ein Artikel, den keine andere Quelle aufgegriffen hat, mit der nächstbesten fremden Story. */
    public record Singleton(long articleId, String source, String title, String url, OffsetDateTime articleTime,
            Long nearestStoryId, String nearestTitle, Double nearestSimilarity) {
    }

    // --- SQL ------------------------------------------------------------------------

    /**
     * Story-Übersicht. Eine Story erscheint, wenn sich ihr Zeitraum mit [:from, :to] überschneidet,
     * sie mindestens :minVoices Stimmen hat (Quellen mit eigenem, nicht übernommenem Artikel;
     * siehe article.copy_of) und (falls :query gesetzt) mindestens einer ihrer
     * Artikel alle Suchbegriffe in Titel oder Teaser enthält. Suche ohne Gross/Klein und Akzente,
     * als Teilwort (V4__search.sql). {ORDER} wird durch einen fest hinterlegten Ausdruck aus
     * {@link StorySort} ersetzt.
     */
    private static final String SELECT_SUMMARIES = """
            with candidates as (
                select st.id, st.first_seen_at, st.last_seen_at, st.article_count, st.centroid,
                       c.*, tr.new_voices,
                       cat.rubric, cat.sensitive, cat.reason as category_reason
                from story st
                cross join lateral (
                    select count(distinct a.source_id) as source_count,
                           count(distinct a.source_id) filter (where a.copy_of is null) as voice_count,
                           -- Stimmen nach Ausrichtung (LeanDistribution)
                           count(distinct a.source_id) filter (where a.copy_of is null and x.lean = 'LINKS')        as v_links,
                           count(distinct a.source_id) filter (where a.copy_of is null and x.lean = 'MITTE_LINKS')  as v_mitte_links,
                           count(distinct a.source_id) filter (where a.copy_of is null and x.lean = 'MITTE')        as v_mitte,
                           count(distinct a.source_id) filter (where a.copy_of is null and x.lean = 'MITTE_RECHTS') as v_mitte_rechts,
                           count(distinct a.source_id) filter (where a.copy_of is null and x.lean = 'RECHTS')       as v_rechts,
                           count(distinct a.source_id) filter (where a.copy_of is null and x.lean = 'KEINE')        as v_keine,
                           count(distinct a.source_id) filter (where a.copy_of is null and x.lean is null)          as v_unbekannt
                    from article a
                    join source x on x.id = a.source_id
                    where a.story_id = st.id
                ) c
                -- Trend: Quellen, deren erster eigener Artikel in der Story im Fenster erschien
                cross join lateral (
                    select count(*) as new_voices
                    from (select min(coalesce(a.published_at, a.fetched_at)) as first_own
                          from article a
                          where a.story_id = st.id
                            and a.copy_of is null
                          group by a.source_id) v
                    where v.first_own >= now() - cast(:trendWindow as interval)
                ) tr
                left join story_category cat on cat.story_id = st.id
                where st.last_seen_at  >= :from
                  and st.first_seen_at <= :to
                  and (cast(:rubrics as text) is null
                       or cat.rubric = any(string_to_array(cast(:rubrics as text), ',')))
                  -- Region: mindestens ein Artikel einer Quelle aus diesen Ländern
                  and (cast(:countries as text) is null or exists (
                        select 1
                        from article a
                        join source x on x.id = a.source_id
                        where a.story_id = st.id
                          and x.country = any(string_to_array(cast(:countries as text), ','))))
                  and (cast(:query as text) is null or exists (
                        select 1
                        from article a
                        where a.story_id = st.id
                          and not exists (
                              select 1
                              from regexp_split_to_table(blickwinkel_norm(cast(:query as text)), ' ') as term
                              where blickwinkel_norm(a.title || ' ' || coalesce(a.teaser, ''))
                                    not like '%' || term || '%')))
            ),
            selected as (
                select *
                from candidates
                where voice_count >= :minVoices
                  and (not cast(:trendOnly as boolean) or new_voices >= :minNewVoices)
                order by {ORDER}
                limit :limit
            )
            select s.id, s.first_seen_at, s.last_seen_at, s.article_count, s.source_count, s.voice_count,
                   s.v_links, s.v_mitte_links, s.v_mitte, s.v_mitte_rechts, s.v_rechts, s.v_keine, s.v_unbekannt,
                   s.new_voices, s.rubric, s.sensitive, s.category_reason,
                   t.title, t.title_article_id, t.title_language, src.codes, src.copy_only
            from selected s
            cross join lateral (
                select a.title, a.id as title_article_id, trim(a.language) as title_language
                from article a
                where a.story_id = s.id
                order by a.embedding <=> s.centroid, a.id
                limit 1
            ) t
            cross join lateral (
                select string_agg(q.code, '|' order by q.name, q.code) as codes,
                       string_agg(q.code, '|' order by q.name, q.code) filter (where not q.own) as copy_only
                from (select x.code, x.name, bool_or(a.copy_of is null) as own
                      from article a
                      join source x on x.id = a.source_id
                      where a.story_id = s.id
                      group by x.code, x.name) q
            ) src
            order by {ORDER}
            """;

    private static final String SELECT_STORY = """
            select st.id, st.first_seen_at, st.last_seen_at,
                   cat.rubric, cat.sensitive, cat.reason as category_reason,
                   (select a.title
                    from article a
                    where a.story_id = st.id
                    order by a.embedding <=> st.centroid, a.id
                    limit 1) as title
            from story st
            left join story_category cat on cat.story_id = st.id
            where st.id = :id
            """;

    private static final String HAS_CATEGORIES = "select exists (select 1 from story_category)";

    /** Artikel einer Story in der Reihenfolge ihres Erscheinens: wer zuerst berichtet hat, steht oben. */
    private static final String SELECT_STORY_ARTICLES = """
            select a.id, src.code as source_code, src.name as source_name, src.section::text as section,
                   src.country, trim(a.language) as language, a.title, a.teaser, a.url,
                   coalesce(a.published_at, a.fetched_at) as article_time, a.similarity,
                   cs.name as copy_of_source,
                   sc.supported as sc_supported, sc.clickbait_level as sc_clickbait, sc.tone_level as sc_tone,
                   sc.framing_left as sc_left, sc.framing_right as sc_right, sc.reasons as sc_reasons
            from article a
            join source src on src.id = a.source_id
            left join article c  on c.id = a.copy_of
            left join source  cs on cs.id = c.source_id
            left join article_score sc on sc.article_id = a.id and sc.judge = 'regeln'
            where a.story_id = :id
            order by article_time, a.id
            """;

    /**
     * Einzelmeldungen: eigene Artikel, deren Story keine andere Stimme enthält (Übernahmen
     * zählen nicht: ein Tagi-Artikel mit BaZ-Kopie bleibt eine Einzelmeldung). Dazu die
     * ähnlichste fremde Story im Clustering-Zeitfenster, als Kalibrier-Hilfe.
     */
    private static final String SELECT_SINGLETONS = """
            with singles as (
                select a.id, a.story_id, a.embedding, a.title, a.url, src.name as source_name,
                       coalesce(a.published_at, a.fetched_at) as article_time
                from article a
                join source src on src.id = a.source_id
                where a.status = 'CLUSTERED'
                  and coalesce(a.published_at, a.fetched_at) >= :since
                  and (cast(:sourceCode as text) is null or src.code = cast(:sourceCode as text))
                  and a.copy_of is null
                  and not exists (select 1
                                  from article o
                                  where o.story_id = a.story_id
                                    and o.source_id <> a.source_id
                                    and o.copy_of is null)
                order by article_time desc, a.id desc
                limit :limit
            )
            select s.id, s.source_name, s.title, s.url, s.article_time,
                   n.story_id as nearest_story_id, n.similarity as nearest_similarity,
                   nt.title as nearest_title
            from singles s
            left join lateral (
                select st.id as story_id, st.centroid, 1 - (st.centroid <=> s.embedding) as similarity
                from story st
                where st.id <> s.story_id
                  and st.last_seen_at  >= s.article_time - cast(:window as interval)
                  and st.first_seen_at <= s.article_time + cast(:window as interval)
                order by st.centroid <=> s.embedding, st.id
                limit 1
            ) n on true
            left join lateral (
                select a.title
                from article a
                where a.story_id = n.story_id
                order by a.embedding <=> n.centroid, a.id
                limit 1
            ) nt on true
            order by s.article_time desc, s.id desc
            """;

    /** Für die REST-API: eine Zeile pro Artikel, gruppiert wird in Java. */
    private static final String SELECT_STORIES_WITH_ARTICLES = """
            with selected as (
                select st.id, st.first_seen_at, st.last_seen_at
                from story st
                where st.last_seen_at >= :since
                  and (select count(distinct a.source_id)
                       from article a
                       where a.story_id = st.id) >= :minSources
                order by st.last_seen_at desc, st.id desc
                limit :limit
            )
            select s.id, s.first_seen_at, s.last_seen_at,
                   src.name as source_name, a.title, a.url, a.published_at, a.similarity
            from selected s
            join article a  on a.story_id = s.id
            join source src on src.id = a.source_id
            order by s.last_seen_at desc, s.id desc, src.name, a.published_at
            """;

    private final JdbcClient jdbc;
    private final Duration window;
    private final CategoryPolicy policy;

    public StoryQueryService(JdbcClient jdbc, BlickwinkelProperties props) {
        this.jdbc = jdbc;
        this.window = props.clustering().window();
        this.policy = CategoryPolicy.of(props.categorizer() == null ? null : props.categorizer().judgedRubrics());
    }

    /** Gibt es überhaupt Rubriken? Ohne Kategorisierer bietet die Übersicht keinen Rubrik-Filter an. */
    public boolean hasCategories() {
        return Boolean.TRUE.equals(jdbc.sql(HAS_CATEGORIES).query(Boolean.class).single());
    }

    public List<StorySummary> search(StoryFilter filter) {
        return jdbc.sql(SELECT_SUMMARIES.replace("{ORDER}", filter.sort().orderBy()))
                .param("from", filter.from())
                .param("to", filter.to())
                .param("minVoices", filter.minVoices())
                .param("trendWindow", Trend.WINDOW.toString())
                .param("query", filter.likeQuery(), Types.VARCHAR)
                .param("rubrics", filter.rubricCodes(), Types.VARCHAR)
                .param("countries", filter.regionCountries(), Types.VARCHAR)
                .param("trendOnly", filter.trendOnly())
                .param("minNewVoices", Trend.MIN_NEW_VOICES)
                .param("limit", clamp(filter.limit()))
                .query((rs, n) -> new StorySummary(
                        rs.getLong("id"),
                        rs.getString("title"),
                        rs.getLong("title_article_id"),
                        rs.getString("title_language"),
                        rs.getObject("first_seen_at", OffsetDateTime.class),
                        rs.getObject("last_seen_at", OffsetDateTime.class),
                        rs.getInt("article_count"),
                        rs.getInt("source_count"),
                        rs.getInt("voice_count"),
                        splitNames(rs.getString("codes")),
                        splitNames(rs.getString("copy_only")),
                        new LeanDistribution(
                                rs.getInt("v_links"),
                                rs.getInt("v_mitte_links"),
                                rs.getInt("v_mitte"),
                                rs.getInt("v_mitte_rechts"),
                                rs.getInt("v_rechts"),
                                rs.getInt("v_keine"),
                                rs.getInt("v_unbekannt")),
                        rs.getInt("new_voices"),
                        category(rs)))
                .list();
    }

    public Optional<StoryDetail> story(long id) {
        return jdbc.sql(SELECT_STORY)
                .param("id", id)
                .query((rs, n) -> {
                    StoryCategory category = category(rs);
                    return new StoryDetail(
                            rs.getLong("id"),
                            rs.getString("title"),
                            rs.getObject("first_seen_at", OffsetDateTime.class),
                            rs.getObject("last_seen_at", OffsetDateTime.class),
                            storyArticles(id),
                            category,
                            policy.languageShown(category));
                })
                .optional();
    }

    public List<Singleton> singletons(int hours, String sourceCode, int limit) {
        String code = sourceCode == null || sourceCode.isBlank() ? null : sourceCode;
        return jdbc.sql(SELECT_SINGLETONS)
                .param("since", since(hours))
                .param("sourceCode", code, Types.VARCHAR)
                .param("window", window.toString())
                .param("limit", clamp(limit))
                .query((rs, n) -> new Singleton(
                        rs.getLong("id"),
                        rs.getString("source_name"),
                        rs.getString("title"),
                        rs.getString("url"),
                        rs.getObject("article_time", OffsetDateTime.class),
                        nullableLong(rs, "nearest_story_id"),
                        rs.getString("nearest_title"),
                        nullableDouble(rs, "nearest_similarity")))
                .list();
    }

    /** Form der bisherigen REST-API: Stories mit allen Artikeln. */
    public List<StoryView> recentStoriesWithArticles(int hours, int minSources, int limit) {
        record Row(long storyId, OffsetDateTime firstSeenAt, OffsetDateTime lastSeenAt, ArticleView article) {
        }
        List<Row> rows = jdbc.sql(SELECT_STORIES_WITH_ARTICLES)
                .param("since", since(hours))
                .param("minSources", minSources)
                .param("limit", clamp(limit))
                .query((rs, n) -> new Row(
                        rs.getLong("id"),
                        rs.getObject("first_seen_at", OffsetDateTime.class),
                        rs.getObject("last_seen_at", OffsetDateTime.class),
                        new ArticleView(
                                rs.getString("source_name"),
                                rs.getString("title"),
                                rs.getString("url"),
                                rs.getObject("published_at", OffsetDateTime.class),
                                nullableFloat(rs, "similarity"))))
                .list();

        Map<Long, StoryView> stories = new LinkedHashMap<>();
        for (Row r : rows) {
            stories.computeIfAbsent(r.storyId(),
                    id -> new StoryView(id, r.firstSeenAt(), r.lastSeenAt(), new ArrayList<>()))
                    .articles().add(r.article());
        }
        return List.copyOf(stories.values());
    }

    private List<StoryArticle> storyArticles(long storyId) {
        return jdbc.sql(SELECT_STORY_ARTICLES)
                .param("id", storyId)
                .query((rs, n) -> new StoryArticle(
                        rs.getLong("id"),
                        rs.getString("source_code"),
                        rs.getString("source_name"),
                        rs.getString("section"),
                        rs.getString("country"),
                        rs.getString("language"),
                        rs.getString("title"),
                        rs.getString("teaser"),
                        rs.getString("url"),
                        rs.getObject("article_time", OffsetDateTime.class),
                        nullableFloat(rs, "similarity"),
                        rs.getString("copy_of_source"),
                        LanguageScore.of(
                                (Boolean) rs.getObject("sc_supported"),
                                rs.getString("sc_clickbait"),
                                rs.getString("sc_tone"),
                                rs.getInt("sc_left"),
                                rs.getInt("sc_right"),
                                rs.getString("sc_reasons"))))
                .list();
    }

    private static StoryCategory category(ResultSet rs) throws SQLException {
        return StoryCategory.of(rs.getString("rubric"), (Boolean) rs.getObject("sensitive"),
                rs.getString("category_reason"));
    }

    private static OffsetDateTime since(int hours) {
        return OffsetDateTime.now(ZoneOffset.UTC).minus(Duration.ofHours(Math.max(hours, 1)));
    }

    private static int clamp(int limit) {
        return Math.min(Math.max(limit, 1), MAX_LIMIT);
    }

    static List<String> splitNames(String names) {
        return names == null || names.isEmpty() ? List.of() : Arrays.asList(names.split("\\|"));
    }

    private static Float nullableFloat(ResultSet rs, String column) throws SQLException {
        float v = rs.getFloat(column);
        return rs.wasNull() ? null : v;
    }

    private static Double nullableDouble(ResultSet rs, String column) throws SQLException {
        double v = rs.getDouble(column);
        return rs.wasNull() ? null : v;
    }

    private static Long nullableLong(ResultSet rs, String column) throws SQLException {
        long v = rs.getLong(column);
        return rs.wasNull() ? null : v;
    }
}
