package ch.chhex.blickwinkel.scoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

import ch.chhex.blickwinkel.config.BlickwinkelProperties;
import ch.chhex.blickwinkel.config.BlickwinkelProperties.Judge;
import ch.chhex.blickwinkel.llm.FakeLlmClient;
import ch.chhex.blickwinkel.llm.LlmClients;
import ch.chhex.blickwinkel.scoring.ArticleScorer.ClickbaitLevel;
import ch.chhex.blickwinkel.scoring.ArticleScorer.ToneLevel;

class LlmJudgeTest {

    private static final List<ArticleText> ARTICLES = List.of(
            new ArticleText(11, "Eklat im Nationalrat: Das steckt dahinter!", "Teaser", "de"),
            new ArticleText(12, "Le Conseil fédéral adopte le budget", null, "fr"));

    private static LlmJudge judge(FakeLlmClient client, String provider) {
        var props = new BlickwinkelProperties(null, null, null, null, null, new Judge(provider, 50, 25), null, List.of());
        return new LlmJudge(new LlmClients(List.of(client)), props, new ObjectMapper());
    }

    @Test
    void urteilProArtikelMitVerbrauch() {
        var client = new FakeLlmClient("""
                {"judgements": [
                  {"id": 11, "clickbait": "CLICKBAIT", "tone": "GEFAERBT", "objectivity": 3,
                   "opinion_as_news": false, "one_sided": true, "reasons": ["Neugierlücke «Das steckt dahinter»"]},
                  {"id": 12, "clickbait": "KEIN", "tone": "SACHLICH", "objectivity": 5,
                   "opinion_as_news": false, "one_sided": false, "reasons": []}
                ]}""");
        var judge = judge(client, "fake");

        var result = judge.judge(ARTICLES);

        assertEquals("fake", judge.id());
        assertEquals("fake-1/low", judge.version());
        assertEquals(1000, result.inputTokens());
        var first = result.judgements().get(0);
        assertEquals(ClickbaitLevel.CLICKBAIT, first.clickbait());
        assertEquals(ToneLevel.GEFAERBT, first.tone());
        assertEquals(3, first.objectivity());
        assertEquals("ja", first.oneSidedLabel());
        assertTrue(result.judgements().get(1).supported());   // Französisch kann das Modell
        assertTrue(client.requests.get(0).user().contains("\"sprache\":\"fr\""));
    }

    @Test
    void fehlendeOderUngueltigeUrteileWerdenNichtErfunden() {
        var judge = judge(new FakeLlmClient("""
                {"judgements": [
                  {"id": 11, "clickbait": "SEHR", "tone": "SACHLICH", "objectivity": 9,
                   "opinion_as_news": true, "one_sided": false, "reasons": []}
                ]}"""), "fake");

        var result = judge.judge(ARTICLES);

        assertNull(result.judgements().get(0).clickbait());
        assertNull(result.judgements().get(0).objectivity());
        assertFalse(result.judgements().get(1).supported());
        assertEquals(12, result.judgements().get(1).articleId());
    }

    @Test
    void fehlerDesAnbietersUndUnbekannterAnbieter() {
        assertThrows(JudgeException.class, () -> judge(new FakeLlmClient(null), "fake").judge(ARTICLES));
        assertThrows(JudgeException.class, () -> judge(new FakeLlmClient("kein json"), "fake").judge(ARTICLES));
        var unbekannt = judge(new FakeLlmClient("{}"), "gibtsnicht");
        assertFalse(unbekannt.available());
        assertEquals("gibtsnicht", unbekannt.id());
    }

    @Test
    void langeTeaserWerdenGekuerzt() {
        var request = judge(new FakeLlmClient("{}"), "fake")
                .request(List.of(new ArticleText(1, "T", "x".repeat(2000), "de")));
        assertTrue(request.user().length() < 800, "Länge " + request.user().length());
        assertTrue(request.user().contains(" …"));
    }
}
