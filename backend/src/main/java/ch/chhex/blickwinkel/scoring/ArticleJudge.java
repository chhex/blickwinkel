package ch.chhex.blickwinkel.scoring;

import java.util.List;
import java.util.Set;

/**
 * Ein Gutachter für die Sprache von Artikeln (Strategie-Pattern). Implementierungen:
 * {@link RulesJudge} (Regeln aus language-rules.yml, gratis, für alle Artikel) und
 * {@link LlmJudge} (Sprachmodell eines wählbaren Anbieters, kostet pro Artikel, vorerst nur im Probelauf).
 * Ergebnisse landen in article_score, eine Zeile pro Artikel und Gutachter.
 */
public interface ArticleJudge {

    /** Kurzname, wird in article_score.judge gespeichert, z.B. «regeln», «anthropic». */
    String id();

    /** Für die Anzeige, z.B. «Regeln (Stufe 1)», «Claude Haiku 5.5». */
    String label();

    /** Fingerabdruck der Regeln bzw. Modell-ID; ändert sie sich, wird neu bewertet. */
    String version();

    /** false, wenn der Gutachter nicht eingerichtet ist (z.B. API-Schlüssel fehlt). */
    boolean available();

    /** Welche Kriterien dieser Gutachter liefert. */
    Set<Criterion> criteria();

    /**
     * Beurteilt die Artikel; das Ergebnis enthält genau ein Urteil pro Artikel.
     *
     * @throws JudgeException wenn der Gutachter (z.B. die API) nicht antwortet
     */
    JudgeResult judge(List<ArticleText> articles);

    /** Urteile plus Verbrauch (bei den Regeln null). */
    record JudgeResult(List<Judgement> judgements, long inputTokens, long outputTokens, double costUsd) {

        public JudgeResult {
            judgements = List.copyOf(judgements);
        }

        public static JudgeResult free(List<Judgement> judgements) {
            return new JudgeResult(judgements, 0, 0, 0);
        }
    }
}
