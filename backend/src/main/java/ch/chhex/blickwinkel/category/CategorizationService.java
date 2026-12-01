package ch.chhex.blickwinkel.category;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import ch.chhex.blickwinkel.config.BlickwinkelProperties;

/**
 * Job: kategorisiert neue und stark gewachsene Stories. Nur Stories mit mindestens
 * {@code minVoices} Stimmen (Einzelmeldungen nicht) und mit Artikeln im Zeitfenster. Pro Lauf
 * höchstens {@code maxBatchesPerRun} Anfragen. Verbrauch und Kosten pro Anfrage in judge_run
 * (judge = «kategorien»), sichtbar auf /status/gutachter. Ohne Anbieter passiert nichts.
 */
@Service
public class CategorizationService {

    private static final Logger log = LoggerFactory.getLogger(CategorizationService.class);

    /** So steht der Kategorisierer in judge_run, getrennt von den Gutachtern. */
    public static final String RUN_JUDGE = "kategorien";

    /** Titel pro Story: aus verschiedenen Quellen, die typischsten zuerst. */
    static final int TITLES_PER_STORY = 4;

    private static final String SELECT_PENDING = """
            with recent as (
                select st.id,
                       count(a.id) as articles,
                       count(distinct a.source_id) filter (where a.copy_of is null) as voices
                from story st
                join article a on a.story_id = st.id
                where st.last_seen_at >= now() - cast(:window as interval)
                group by st.id
            )
            select r.id, r.articles
            from recent r
            left join story_category c on c.story_id = r.id
            where r.voices >= :minVoices
              and (c.story_id is null
                   or c.categorizer <> :categorizer
                   or c.version <> :version
                   or r.articles >= c.article_count * :regrow)
            order by c.story_id is not null, r.voices desc, r.id desc
            limit :limit
            """;

    /** Eigene Artikel, einer pro Quelle (der typischste), davon die typischsten pro Story. */
    private static final String SELECT_TITLES = """
            select story_id, title
            from (select p.story_id, p.title,
                         row_number() over (partition by p.story_id order by p.similarity desc nulls last, p.id) as rn
                  from (select distinct on (a.story_id, a.source_id) a.story_id, a.id, a.title, a.similarity
                        from article a
                        where a.story_id = any(string_to_array(:ids, ',')::bigint[])
                          and a.copy_of is null
                        order by a.story_id, a.source_id, a.similarity desc nulls last, a.id) p) t
            where rn <= :perStory
            order by story_id, rn
            """;

    private static final String INSERT_RUN = """
            insert into judge_run (judge, judge_version, articles, input_tokens, output_tokens, cost_usd, error)
            values (:judge, :version, :articles, :in, :out, :cost, :error)
            returning id
            """;

    private static final String UPSERT = """
            insert into story_category (story_id, categorizer, version, rubric, sensitive, reason, article_count, run_id)
            values (:storyId, :categorizer, :version, :rubric, :sensitive, :reason, :articles, :runId)
            on conflict (story_id) do update set
                categorizer    = excluded.categorizer,
                version        = excluded.version,
                rubric         = excluded.rubric,
                sensitive      = excluded.sensitive,
                reason         = excluded.reason,
                article_count  = excluded.article_count,
                run_id         = excluded.run_id,
                categorized_at = now()
            """;

    /** Für /status/gutachter: Rubriken der letzten 7 Tage und Kosten der letzten 30 Tage. */
    private static final String SELECT_RUBRIC_COUNTS = """
            select c.rubric, count(*) as stories, count(*) filter (where c.sensitive) as sensitive
            from story_category c
            join story st on st.id = c.story_id
            where st.last_seen_at >= now() - interval '7 days'
            group by c.rubric
            order by count(*) desc
            """;

    private static final String SELECT_COSTS = """
            select count(*) as runs,
                   coalesce(sum(articles), 0) as stories,
                   coalesce(sum(cost_usd), 0) as cost,
                   count(*) filter (where error is not null) as errors,
                   (select error from judge_run where judge = :judge and error is not null
                    and started_at >= now() - interval '1 day' order by id desc limit 1) as last_error
            from judge_run
            where judge = :judge
              and started_at >= now() - interval '30 days'
            """;

    public record RubricCount(Rubric rubric, long stories, long sensitive) {
    }

    /** Übersicht für die Statusseite. */
    public record Overview(boolean available, String version, List<RubricCount> rubrics, long runs30d,
            long stories30d, double cost30d, long errors30d, String lastError) {
    }

    private record Pending(long id, int articles) {
    }

    private final JdbcClient jdbc;
    private final StoryCategorizer categorizer;
    private final BlickwinkelProperties.Categorizer cfg;

    public CategorizationService(JdbcClient jdbc, StoryCategorizer categorizer, BlickwinkelProperties props) {
        this.jdbc = jdbc;
        this.categorizer = categorizer;
        this.cfg = props.categorizer() != null ? props.categorizer()
                : new BlickwinkelProperties.Categorizer("anthropic", 50, 4, 2, Duration.ofHours(48), 2.0, null);
    }

    @Scheduled(fixedDelayString = "${blickwinkel.categorizer.interval:PT15M}", initialDelayString = "PT2M")
    public void categorizePending() {
        if (!categorizer.available()) {
            return;
        }
        int batchSize = Math.max(cfg.batchSize(), 1);
        int total = 0;
        double cost = 0;
        for (int round = 0; round < Math.max(cfg.maxBatchesPerRun(), 1); round++) {
            List<Pending> batch = pending(batchSize);
            if (batch.isEmpty()) {
                break;
            }
            Map<Long, List<String>> titles = titles(batch.stream().map(Pending::id).toList());
            List<StoryText> texts = batch.stream()
                    .filter(p -> titles.containsKey(p.id()))
                    .map(p -> new StoryText(p.id(), titles.get(p.id())))
                    .toList();
            StoryCategorizer.Result result;
            try {
                result = categorizer.categorize(texts);
            } catch (CategorizerException e) {
                log.warn("Kategorisieren fehlgeschlagen: {}", e.getMessage());
                insertRun(texts.size(), 0, 0, 0, e.getMessage());
                break;
            }
            long runId = insertRun(texts.size(), result.inputTokens(), result.outputTokens(), result.costUsd(), null);
            for (Pending p : batch) {
                StoryCategory c = result.categories().get(p.id());
                if (c != null) {
                    store(p, c, runId);
                }
            }
            total += result.categories().size();
            cost += result.costUsd();
            if (result.categories().isEmpty()) {
                break; // nichts Brauchbares zurück: nicht dieselben Stories gleich nochmals schicken
            }
        }
        if (total > 0) {
            log.info("{} Stories kategorisiert ({}), {} USD", total, categorizer.version(), String.format("%.4f", cost));
        }
    }

    private List<Pending> pending(int limit) {
        return jdbc.sql(SELECT_PENDING)
                .param("window", cfg.window() == null ? "PT48H" : cfg.window().toString())
                .param("minVoices", Math.max(cfg.minVoices(), 1))
                .param("categorizer", categorizer.id())
                .param("version", categorizer.version())
                .param("regrow", cfg.regrowFactor() > 1 ? cfg.regrowFactor() : 2.0)
                .param("limit", limit)
                .query((rs, n) -> new Pending(rs.getLong("id"), rs.getInt("articles")))
                .list();
    }

    Map<Long, List<String>> titles(List<Long> storyIds) {
        Map<Long, List<String>> result = new LinkedHashMap<>();
        jdbc.sql(SELECT_TITLES)
                .param("ids", storyIds.stream().map(String::valueOf).collect(Collectors.joining(",")))
                .param("perStory", TITLES_PER_STORY)
                .query((rs, n) -> Map.entry(rs.getLong("story_id"), rs.getString("title")))
                .list()
                .forEach(e -> result.computeIfAbsent(e.getKey(), k -> new ArrayList<>()).add(e.getValue()));
        return result;
    }

    private long insertRun(int stories, long in, long out, double cost, String error) {
        return jdbc.sql(INSERT_RUN)
                .param("judge", RUN_JUDGE)
                .param("version", categorizer.id() + "/" + categorizer.version())
                .param("articles", stories)
                .param("in", in)
                .param("out", out)
                .param("cost", cost)
                .param("error", error)
                .query(Long.class).single();
    }

    private void store(Pending p, StoryCategory c, long runId) {
        jdbc.sql(UPSERT)
                .param("storyId", p.id())
                .param("categorizer", categorizer.id())
                .param("version", categorizer.version())
                .param("rubric", c.rubric().code())
                .param("sensitive", c.sensitive())
                .param("reason", c.reason())
                .param("articles", p.articles())
                .param("runId", runId)
                .update();
    }

    public Overview overview() {
        record Row(String rubric, long stories, long sensitive) {
        }
        List<RubricCount> rubrics = jdbc.sql(SELECT_RUBRIC_COUNTS)
                .query((rs, n) -> new Row(rs.getString("rubric"), rs.getLong("stories"), rs.getLong("sensitive")))
                .list().stream()
                .flatMap(r -> Rubric.fromCode(r.rubric()).map(x -> new RubricCount(x, r.stories(), r.sensitive())).stream())
                .toList();
        return jdbc.sql(SELECT_COSTS).param("judge", RUN_JUDGE)
                .query((rs, n) -> new Overview(categorizer.available(), categorizer.id() + "/" + categorizer.version(),
                        rubrics, rs.getLong("runs"), rs.getLong("stories"), rs.getDouble("cost"),
                        rs.getLong("errors"), rs.getString("last_error")))
                .single();
    }
}
