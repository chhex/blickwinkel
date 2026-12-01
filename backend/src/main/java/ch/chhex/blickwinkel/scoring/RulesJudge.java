package ch.chhex.blickwinkel.scoring;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import org.springframework.stereotype.Component;

import ch.chhex.blickwinkel.scoring.ArticleScorer.Score;

/**
 * Der einfache Gutachter: Regeln aus language-rules.yml ({@link ArticleScorer}). Liefert
 * Clickbait, Tonalität und Kampfbegriffe; Objektivität, getarnte Meinung und Einseitigkeit
 * kann er nicht und lässt sie bewusst leer statt sie aus Wortlisten zu raten.
 */
@Component
public class RulesJudge implements ArticleJudge {

    public static final String ID = "regeln";

    private final ArticleScorer scorer;

    public RulesJudge(ArticleScorer scorer) {
        this.scorer = scorer;
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public String label() {
        return "Regeln (Stufe 1)";
    }

    @Override
    public String version() {
        return scorer.rulesVersion();
    }

    @Override
    public boolean available() {
        return true;
    }

    @Override
    public Set<Criterion> criteria() {
        return EnumSet.of(Criterion.CLICKBAIT, Criterion.TONE, Criterion.FRAMING);
    }

    @Override
    public JudgeResult judge(List<ArticleText> articles) {
        return JudgeResult.free(articles.stream().map(this::judgeOne).toList());
    }

    Judgement judgeOne(ArticleText a) {
        Score s = scorer.score(a.title(), a.teaser(), a.language());
        if (!s.supported()) {
            return Judgement.unsupported(a.id());
        }
        return new Judgement(a.id(), true, s.clickbait(), s.tone(), null, null, null, s.framingLeft(),
                s.framingRight(), s.reasons());
    }
}
