package ch.chhex.blickwinkel.scoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import ch.chhex.blickwinkel.scoring.ArticleScorer.ClickbaitLevel;

/** Der einfache Gutachter liefert, was die Regeln können, und lässt den Rest leer. */
class RulesJudgeTest {

    private final RulesJudge judge = new RulesJudge(new ScoringConfig().articleScorer());

    RulesJudgeTest() throws Exception {
    }

    @Test
    void urteilProArtikelOhneUnbekannteKriterien() {
        var result = judge.judge(List.of(
                new ArticleText(1, "Eklat im Nationalrat: Das steckt dahinter!", null, "de"),
                new ArticleText(2, "Un scandale absolu !", null, "fr")));

        assertEquals(0, result.inputTokens());
        assertEquals(0.0, result.costUsd());
        var de = result.judgements().get(0);
        assertEquals(1, de.articleId());
        assertEquals(ClickbaitLevel.CLICKBAIT, de.clickbait());
        assertNull(de.objectivity());
        assertNull(de.opinionAsNews());
        assertEquals("–", de.oneSidedLabel());
        assertFalse(result.judgements().get(1).supported());

        assertTrue(judge.available());
        assertFalse(judge.criteria().contains(Criterion.OBJECTIVITY));
        assertEquals(12, judge.version().length());
    }
}
