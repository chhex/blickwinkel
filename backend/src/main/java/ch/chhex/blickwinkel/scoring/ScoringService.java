package ch.chhex.blickwinkel.scoring;

import java.sql.Types;
import java.util.ArrayList;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.SqlParameterValue;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import ch.chhex.blickwinkel.scoring.ArticleScorer.Score;

/**
 * Sprachanalyse als eigener Schritt neben Embedding und Clustering, unabhängig vom Status:
 * bewertet jeden Artikel ohne Bewertung oder mit einer Bewertung nach älteren Regeln.
 * Nach einer Änderung von language-rules.yml werden so alle Artikel neu bewertet; das ist
 * reine Textsuche ohne Ollama und dauert für zehntausende Artikel nur Sekunden.
 *
 * <p>Läuft nur für den Gutachter {@link RulesJudge} (gratis); bezahlte Gutachter laufen von
 * Hand im Probelauf ({@link JudgeProbeService}). Nutzt den {@link ArticleScorer} direkt, weil
 * die Punktzahlen (Clickbait-, Tonpunkte) nur die Regeln kennen und fürs Kalibrieren mit
 * gespeichert werden.</p>
 */
@Service
public class ScoringService {

    private static final Logger log = LoggerFactory.getLogger(ScoringService.class);

    private static final String SELECT_PENDING = """
            select a.id, a.title, a.teaser, trim(a.language) as language
            from article a
            left join article_score s on s.article_id = a.id and s.judge = 'regeln'
            where s.article_id is null
               or s.judge_version <> :version
            order by a.id
            limit :limit
            """;

    private static final String UPSERT = """
            insert into article_score (article_id, judge, judge_version, supported, clickbait_points, clickbait_level,
                                       tone_points, tone_level, framing_left, framing_right, reasons, scored_at)
            values (?, 'regeln', ?, ?, ?, ?, ?, ?, ?, ?, ?, now())
            on conflict (article_id, judge) do update set
                judge_version    = excluded.judge_version,
                supported        = excluded.supported,
                clickbait_points = excluded.clickbait_points,
                clickbait_level  = excluded.clickbait_level,
                tone_points      = excluded.tone_points,
                tone_level       = excluded.tone_level,
                framing_left     = excluded.framing_left,
                framing_right    = excluded.framing_right,
                reasons          = excluded.reasons,
                scored_at        = excluded.scored_at
            """;

    /** Höchstens so viele Pakete pro Lauf, damit ein Neubewerten andere Jobs nicht lange blockiert. */
    private static final int MAX_BATCHES_PER_RUN = 25;

    private record Pending(long id, String title, String teaser, String language) {
    }

    private final JdbcClient jdbc;
    private final JdbcTemplate jdbcTemplate;
    private final ArticleScorer scorer;
    private final int batchSize;

    public ScoringService(JdbcClient jdbc, JdbcTemplate jdbcTemplate, ArticleScorer scorer,
            @Value("${blickwinkel.scoring.batch-size:2000}") int batchSize) {
        this.jdbc = jdbc;
        this.jdbcTemplate = jdbcTemplate;
        this.scorer = scorer;
        this.batchSize = batchSize;
    }

    @Scheduled(fixedDelayString = "${blickwinkel.scoring.interval:PT1M}", initialDelayString = "PT30S")
    public void scorePending() {
        int total = 0;
        for (int round = 0; round < MAX_BATCHES_PER_RUN; round++) {
            List<Pending> batch = jdbc.sql(SELECT_PENDING)
                    .param("version", scorer.rulesVersion())
                    .param("limit", batchSize)
                    .query((rs, n) -> new Pending(rs.getLong("id"), rs.getString("title"), rs.getString("teaser"),
                            rs.getString("language")))
                    .list();
            if (batch.isEmpty()) {
                break;
            }
            List<Object[]> args = new ArrayList<>(batch.size());
            for (Pending p : batch) {
                args.add(row(p.id(), scorer.score(p.title(), p.teaser(), p.language())));
            }
            jdbcTemplate.batchUpdate(UPSERT, args);
            total += batch.size();
        }
        if (total > 0) {
            log.info("{} Artikel sprachlich bewertet (Regeln {})", total, scorer.rulesVersion());
        }
    }

    private Object[] row(long id, Score s) {
        return new Object[] {
                id,
                scorer.rulesVersion(),
                s.supported(),
                s.supported() ? s.clickbaitPoints() : new SqlParameterValue(Types.INTEGER, null),
                new SqlParameterValue(Types.VARCHAR, s.clickbait() == null ? null : s.clickbait().name()),
                s.supported() ? s.tonePoints() : new SqlParameterValue(Types.INTEGER, null),
                new SqlParameterValue(Types.VARCHAR, s.tone() == null ? null : s.tone().name()),
                s.framingLeft(),
                s.framingRight(),
                new SqlParameterValue(Types.VARCHAR, s.reasons().isEmpty() ? null : String.join("\n", s.reasons())),
        };
    }
}
