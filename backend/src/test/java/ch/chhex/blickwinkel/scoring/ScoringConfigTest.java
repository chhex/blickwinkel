package ch.chhex.blickwinkel.scoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import ch.chhex.blickwinkel.scoring.ArticleScorer.ClickbaitLevel;

/** Die echte language-rules.yml lässt sich laden und greift bei typischen Schlagzeilen. */
class ScoringConfigTest {

    @Test
    void echteRegelnLadenUndGreifen() throws Exception {
        ArticleScorer scorer = new ScoringConfig().articleScorer();
        assertEquals(12, scorer.rulesVersion().length());

        assertEquals(ClickbaitLevel.CLICKBAIT, scorer.score("Eklat im Nationalrat: Das steckt dahinter!", null, "de").clickbait());
        assertEquals(1, scorer.score("Klimakleber blockieren die Hardbrücke", null, "de").framingRight());
        assertEquals(1, scorer.score("Hay que frenar la violencia machista", null, "es").framingLeft());
        assertTrue(scorer.score("Fed holds rates steady", null, "en").reasons().isEmpty());
        // «irren» ist auch ein Verb und steht bewusst nicht in der Liste
        assertTrue(scorer.score("Die Experten irren sich", null, "de").reasons().isEmpty());
        assertFalse(scorer.score("Un scandale absolu !", null, "fr").supported());
    }

    @Test
    void fingerabdruckAendertSichMitDemInhalt() {
        assertFalse(ScoringConfig.fingerprint("a".getBytes()).equals(ScoringConfig.fingerprint("b".getBytes())));
    }
}
