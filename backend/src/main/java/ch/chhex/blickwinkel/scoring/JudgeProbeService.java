package ch.chhex.blickwinkel.scoring;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.SqlParameterValue;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import ch.chhex.blickwinkel.config.BlickwinkelProperties;
import ch.chhex.blickwinkel.scoring.ArticleJudge.JudgeResult;
import ch.chhex.blickwinkel.scoring.ArticleScorer.ClickbaitLevel;
import ch.chhex.blickwinkel.scoring.ArticleScorer.ToneLevel;

/**
 * Probelauf: ein bezahlter Gutachter bewertet eine Stichprobe aktueller Artikel, das Ergebnis
 * steht neben dem der Regeln (/status/gutachter). Stichprobe: eigene Artikel (keine Übernahmen)
 * aus Stories mit mindestens 3 Stimmen der letzten 24 Stunden, also das, was auf der Übersicht
 * erscheint. Verbrauch und Kosten pro Lauf in judge_run.
 */
@Service
public class JudgeProbeService {

    private static final Logger log = LoggerFactory.getLogger(JudgeProbeService.class);

    static final int MIN_VOICES = 3;

    private static final String SELECT_SAMPLE = """
            with recent as (
                select a.id, a.story_id, a.source_id, a.title, a.teaser, trim(a.language) as language
                from article a
                where a.status = 'CLUSTERED'
                  and a.copy_of is null
                  and coalesce(a.published_at, a.fetched_at) >= now() - interval '24 hours'
            ), stories as (
                select story_id from recent group by story_id having count(distinct source_id) >= :minVoices
            )
            select r.id, r.title, r.teaser, r.language
            from recent r
            join stories s on s.story_id = r.story_id
            order by random()
            limit :limit
            """;

    private static final String INSERT_RUN = """
            insert into judge_run (judge, judge_version, articles) values (:judge, :version, :articles)
            returning id
            """;

    private static final String FINISH_RUN = """
            update judge_run
            set input_tokens = :in, output_tokens = :out, cost_usd = :cost, error = :error
            where id = :id
            """;

    private static final String UPSERT = """
            insert into article_score (article_id, judge, judge_version, supported, clickbait_level, tone_level,
                                       objectivity, opinion_as_news, one_sided, framing_left, framing_right,
                                       reasons, run_id, scored_at)
            values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, now())
            on conflict (article_id, judge) do update set
                judge_version   = excluded.judge_version,
                supported       = excluded.supported,
                clickbait_level = excluded.clickbait_level,
                tone_level      = excluded.tone_level,
                objectivity     = excluded.objectivity,
                opinion_as_news = excluded.opinion_as_news,
                one_sided       = excluded.one_sided,
                framing_left    = excluded.framing_left,
                framing_right   = excluded.framing_right,
                reasons         = excluded.reasons,
                run_id          = excluded.run_id,
                scored_at       = excluded.scored_at
            """;

    private static final String SELECT_RUNS = """
            select id, judge, judge_version, started_at, articles, input_tokens, output_tokens, cost_usd, error
            from judge_run
            where (cast(:id as bigint) is null or id = cast(:id as bigint))
              and judge <> 'kategorien'
            order by id desc
            limit :limit
            """;

    /** Artikel eines Laufs mit dem Urteil des Laufs und dem der Regeln daneben. */
    private static final String SELECT_RUN_ARTICLES = """
            select a.id, a.url, a.title, a.teaser, trim(a.language) as language, a.story_id,
                   src.code as source_code, src.name as source_name,
                   j.supported as j_supported, j.clickbait_level as j_clickbait, j.tone_level as j_tone,
                   j.objectivity as j_objectivity, j.opinion_as_news as j_opinion, j.one_sided as j_one_sided,
                   j.framing_left as j_left, j.framing_right as j_right, j.reasons as j_reasons,
                   r.supported as r_supported, r.clickbait_level as r_clickbait, r.tone_level as r_tone,
                   r.objectivity as r_objectivity, r.opinion_as_news as r_opinion, r.one_sided as r_one_sided,
                   r.framing_left as r_left, r.framing_right as r_right, r.reasons as r_reasons
            from article_score j
            join article a  on a.id = j.article_id
            join source src on src.id = a.source_id
            left join article_score r on r.article_id = a.id and r.judge = 'regeln'
            where j.run_id = :runId
            order by src.name, a.id
            """;

    /** Für die Hochrechnung: eigene und alle Artikel pro Tag (Schnitt über 7 Tage). */
    private static final String SELECT_VOLUME = """
            select count(*) / 7.0 as per_day
            from article a
            where coalesce(a.published_at, a.fetched_at) >= now() - interval '7 days'
            """;

    public record Run(long id, String judge, String version, OffsetDateTime startedAt, int articles,
            long inputTokens, long outputTokens, double costUsd, String error) {

        public double costPerArticle() {
            return articles == 0 ? 0 : costUsd / articles;
        }
    }

    /** Eine Zeile im Vergleich; die Felder id/url/title/teaser/language braucht article-text.html. */
    public record Row(long id, String url, String title, String teaser, String language, long storyId,
            String sourceCode, String source, Judgement rules, Judgement judge) {

        public boolean clickbaitDiffers() {
            return differs(rules, judge, Judgement::clickbait);
        }

        public boolean toneDiffers() {
            return differs(rules, judge, Judgement::tone);
        }

        private static boolean differs(Judgement a, Judgement b, Function<Judgement, Object> f) {
            return a != null && b != null && a.supported() && b.supported() && f.apply(a) != f.apply(b);
        }
    }

    /** Übereinstimmung, nur über Artikel, die beide bewertet haben. */
    public record Agreement(int compared, int clickbait, int tone) {

        public int clickbaitPercent() {
            return compared == 0 ? 0 : Math.round(100f * clickbait / compared);
        }

        public int tonePercent() {
            return compared == 0 ? 0 : Math.round(100f * tone / compared);
        }

        public static Agreement of(List<Row> rows) {
            int n = 0, c = 0, t = 0;
            for (Row r : rows) {
                if (r.rules() != null && r.judge() != null && r.rules().supported() && r.judge().supported()) {
                    n++;
                    c += r.clickbaitDiffers() ? 0 : 1;
                    t += r.toneDiffers() ? 0 : 1;
                }
            }
            return new Agreement(n, c, t);
        }
    }

    public record RunDetail(Run run, List<Row> rows, Agreement agreement) {
    }

    private final JdbcClient jdbc;
    private final JdbcTemplate jdbcTemplate;
    private final Map<String, ArticleJudge> judges;
    private final int probeSize;
    private final AtomicBoolean running = new AtomicBoolean();

    public JudgeProbeService(JdbcClient jdbc, JdbcTemplate jdbcTemplate, List<ArticleJudge> judges,
            BlickwinkelProperties props) {
        this.jdbc = jdbc;
        this.jdbcTemplate = jdbcTemplate;
        this.judges = judges.stream().collect(Collectors.toMap(ArticleJudge::id, Function.identity()));
        this.probeSize = props.judge() == null || props.judge().probeSize() <= 0 ? 50 : props.judge().probeSize();
    }

    /** Gutachter für den Probelauf: alle ausser den Regeln, die laufen ohnehin für alle Artikel. */
    public List<ArticleJudge> probeJudges() {
        return judges.values().stream().filter(j -> !RulesJudge.ID.equals(j.id())).toList();
    }

    public Optional<ArticleJudge> judge(String id) {
        return Optional.ofNullable(judges.get(id));
    }

    public int probeSize() {
        return probeSize;
    }

    public boolean isRunning() {
        return running.get();
    }

    /**
     * Bewertet eine neue Stichprobe mit dem Gutachter. Synchron (ein paar Anfragen à 10–30 s);
     * ein zweiter Klick während eines Laufs wird abgewiesen.
     *
     * @return die ID des Laufs; auch bei einem Fehler wird der Lauf mit Meldung gespeichert
     */
    public long probe(String judgeId) {
        ArticleJudge judge = judge(judgeId).filter(ArticleJudge::available)
                .orElseThrow(() -> new JudgeException("Gutachter «" + judgeId + "» ist nicht eingerichtet."));
        if (!running.compareAndSet(false, true)) {
            throw new JudgeException("Ein Probelauf läuft schon.");
        }
        try {
            List<ArticleText> sample = sample(probeSize);
            long runId = jdbc.sql(INSERT_RUN)
                    .param("judge", judge.id())
                    .param("version", judge.version())
                    .param("articles", sample.size())
                    .query(Long.class).single();
            int batch = judge instanceof LlmJudge l ? l.batchSize() : sample.size();
            long in = 0, out = 0;
            double cost = 0;
            String error = null;
            for (int i = 0; i < sample.size(); i += batch) {
                try {
                    JudgeResult r = judge.judge(sample.subList(i, Math.min(sample.size(), i + batch)));
                    store(judge, runId, r.judgements());
                    in += r.inputTokens();
                    out += r.outputTokens();
                    cost += r.costUsd();
                } catch (JudgeException e) {
                    log.warn("Probelauf {} mit {}: {}", runId, judge.id(), e.getMessage());
                    error = e.getMessage();
                    break;
                }
            }
            jdbc.sql(FINISH_RUN)
                    .param("id", runId).param("in", in).param("out", out).param("cost", cost)
                    .param("error", error)
                    .update();
            log.info("Probelauf {} mit {}: {} Artikel, {} / {} Tokens, {} USD", runId, judge.id(), sample.size(),
                    in, out, String.format("%.4f", cost));
            return runId;
        } finally {
            running.set(false);
        }
    }

    List<ArticleText> sample(int limit) {
        return jdbc.sql(SELECT_SAMPLE)
                .param("minVoices", MIN_VOICES)
                .param("limit", limit)
                .query((rs, n) -> new ArticleText(rs.getLong("id"), rs.getString("title"), rs.getString("teaser"),
                        rs.getString("language")))
                .list();
    }

    private void store(ArticleJudge judge, long runId, List<Judgement> judgements) {
        List<Object[]> args = new ArrayList<>(judgements.size());
        for (Judgement j : judgements) {
            args.add(new Object[] {
                    j.articleId(),
                    judge.id(),
                    judge.version(),
                    j.supported(),
                    new SqlParameterValue(Types.VARCHAR, j.clickbait() == null ? null : j.clickbait().name()),
                    new SqlParameterValue(Types.VARCHAR, j.tone() == null ? null : j.tone().name()),
                    new SqlParameterValue(Types.INTEGER, j.objectivity()),
                    new SqlParameterValue(Types.BOOLEAN, j.opinionAsNews()),
                    new SqlParameterValue(Types.BOOLEAN, j.oneSided()),
                    j.framingLeft(),
                    j.framingRight(),
                    new SqlParameterValue(Types.VARCHAR, j.reasons().isEmpty() ? null : String.join("\n", j.reasons())),
                    runId,
            });
        }
        jdbcTemplate.batchUpdate(UPSERT, args);
    }

    public List<Run> runs(int limit) {
        return runs(null, limit);
    }

    private List<Run> runs(Long id, int limit) {
        return jdbc.sql(SELECT_RUNS).param("id", id, Types.BIGINT).param("limit", limit).query((rs, n) -> new Run(
                rs.getLong("id"), rs.getString("judge"), rs.getString("judge_version"),
                rs.getObject("started_at", OffsetDateTime.class), rs.getInt("articles"),
                rs.getLong("input_tokens"), rs.getLong("output_tokens"), rs.getDouble("cost_usd"),
                rs.getString("error"))).list();
    }

    public Optional<RunDetail> detail(long runId) {
        Optional<Run> run = runs(runId, 1).stream().findFirst();
        return run.map(r -> {
            List<Row> rows = jdbc.sql(SELECT_RUN_ARTICLES).param("runId", runId).query((rs, n) -> new Row(
                    rs.getLong("id"), rs.getString("url"), rs.getString("title"), rs.getString("teaser"),
                    rs.getString("language"), rs.getLong("story_id"), rs.getString("source_code"),
                    rs.getString("source_name"), judgement(rs, "r_"), judgement(rs, "j_"))).list();
            return new RunDetail(r, rows, Agreement.of(rows));
        });
    }

    /** Artikel pro Tag im Schnitt der letzten 7 Tage, für die Kosten-Hochrechnung. */
    public double articlesPerDay() {
        Double d = jdbc.sql(SELECT_VOLUME).query(Double.class).single();
        return d == null ? 0 : d;
    }

    /** Liest ein Urteil mit Spalten-Präfix; null, wenn der Gutachter den Artikel nie gesehen hat. */
    static Judgement judgement(ResultSet rs, String p) throws SQLException {
        Object supported = rs.getObject(p + "supported");
        if (supported == null) {
            return null;
        }
        long id = rs.getLong("id");
        if (!rs.getBoolean(p + "supported")) {
            return Judgement.unsupported(id);
        }
        String cb = rs.getString(p + "clickbait");
        String tone = rs.getString(p + "tone");
        String reasons = rs.getString(p + "reasons");
        return new Judgement(id, true,
                cb == null ? null : ClickbaitLevel.valueOf(cb),
                tone == null ? null : ToneLevel.valueOf(tone),
                (Integer) rs.getObject(p + "objectivity"),
                (Boolean) rs.getObject(p + "opinion"),
                (Boolean) rs.getObject(p + "one_sided"),
                rs.getInt(p + "left"), rs.getInt(p + "right"),
                reasons == null ? List.of() : Arrays.asList(reasons.split("\n")));
    }
}
