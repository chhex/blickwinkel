package ch.chhex.blickwinkel.scoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import ch.chhex.blickwinkel.scoring.ArticleScorer.ClickbaitLevel;
import ch.chhex.blickwinkel.scoring.ArticleScorer.ToneLevel;
import ch.chhex.blickwinkel.scoring.JudgeProbeService.Agreement;
import ch.chhex.blickwinkel.scoring.JudgeProbeService.Row;

class JudgeProbeServiceTest {

    private static Judgement j(long id, ClickbaitLevel cb, ToneLevel tone) {
        return new Judgement(id, true, cb, tone, null, null, null, 0, 0, List.of());
    }

    private static Row row(long id, Judgement rules, Judgement llm) {
        return new Row(id, "u", "t", null, "de", 1, "nzz", "NZZ", rules, llm);
    }

    @Test
    void uebereinstimmungNurUeberArtikelDieBeideBewertet() {
        var rows = List.of(
                row(1, j(1, ClickbaitLevel.KEIN, ToneLevel.SACHLICH), j(1, ClickbaitLevel.KEIN, ToneLevel.GEFAERBT)),
                row(2, j(2, ClickbaitLevel.LEICHT, ToneLevel.SACHLICH), j(2, ClickbaitLevel.KEIN, ToneLevel.SACHLICH)),
                row(3, Judgement.unsupported(3), j(3, ClickbaitLevel.KEIN, ToneLevel.SACHLICH)),
                row(4, null, j(4, ClickbaitLevel.KEIN, ToneLevel.SACHLICH)));

        var ag = Agreement.of(rows);

        assertEquals(2, ag.compared());
        assertEquals(50, ag.clickbaitPercent());
        assertEquals(50, ag.tonePercent());
        assertTrue(rows.get(0).toneDiffers());
        assertFalse(rows.get(0).clickbaitDiffers());
        assertFalse(rows.get(2).clickbaitDiffers());   // Regeln konnten nicht: keine Abweichung
    }
}
