package ch.chhex.blickwinkel.scoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import com.fasterxml.jackson.databind.ObjectMapper;

import ch.chhex.blickwinkel.config.BlickwinkelProperties;
import ch.chhex.blickwinkel.config.BlickwinkelProperties.Anthropic;
import ch.chhex.blickwinkel.config.BlickwinkelProperties.Judge;
import ch.chhex.blickwinkel.scoring.ArticleScorer.ClickbaitLevel;
import ch.chhex.blickwinkel.scoring.ArticleScorer.ToneLevel;

class AnthropicJudgeTest {

    private static BlickwinkelProperties props(String key, boolean disableThinking) {
        var a = new Anthropic(key, "https://api.anthropic.com", "2023-06-01", "claude-haiku-5-5",
                "Claude Haiku 5.5", "low", disableThinking, 25, 8000, 0.10, 0.50);
        return new BlickwinkelProperties(null, null, null, null, new Judge(50, a), List.of());
    }

    private record Setup(AnthropicJudge judge, MockRestServiceServer server) {
    }

    private static Setup setup(String key, boolean disableThinking) {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        return new Setup(new AnthropicJudge(builder, props(key, disableThinking), new ObjectMapper(), false), server);
    }

    private static final List<ArticleText> ARTICLES = List.of(
            new ArticleText(11, "Eklat im Nationalrat: Das steckt dahinter!", "Teaser", "de"),
            new ArticleText(12, "Le Conseil fédéral adopte le budget", null, "fr"));

    private static String response(String json) {
        return """
                {"id": "msg_1", "type": "message", "role": "assistant", "model": "claude-haiku-5-5",
                 "content": [{"type": "thinking", "thinking": ""}, {"type": "text", "text": %s}],
                 "stop_reason": "end_turn",
                 "usage": {"input_tokens": 1000, "output_tokens": 400, "cache_read_input_tokens": 0}}
                """.formatted(quote(json));
    }

    private static String quote(String s) {
        try {
            return new ObjectMapper().writeValueAsString(s);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void bewertetMehrereArtikelInEinerAnfrage() {
        var s = setup("sk-ant-test", false);
        s.server().expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("x-api-key", "sk-ant-test"))
                .andExpect(header("anthropic-version", "2023-06-01"))
                .andExpect(jsonPath("$.model").value("claude-haiku-5-5"))
                .andExpect(jsonPath("$.output_config.effort").value("low"))
                .andExpect(jsonPath("$.output_config.format.type").value("json_schema"))
                .andExpect(jsonPath("$.output_config.format.schema.additionalProperties").value(false))
                .andExpect(jsonPath("$.temperature").doesNotExist())
                .andExpect(jsonPath("$.thinking").doesNotExist())
                .andExpect(jsonPath("$.messages[0].role").value("user"))
                .andRespond(withSuccess(response("""
                        {"judgements": [
                          {"id": 11, "clickbait": "CLICKBAIT", "tone": "GEFAERBT", "objectivity": 3,
                           "opinion_as_news": false, "one_sided": false,
                           "reasons": ["Neugierlücke «Das steckt dahinter»"]},
                          {"id": 12, "clickbait": "KEIN", "tone": "SACHLICH", "objectivity": 5,
                           "opinion_as_news": false, "one_sided": false, "reasons": []}
                        ]}"""), MediaType.APPLICATION_JSON));

        var result = s.judge().judge(ARTICLES);

        s.server().verify();
        assertEquals(1000, result.inputTokens());
        assertEquals(400, result.outputTokens());
        assertEquals(0.0003, result.costUsd(), 1e-9);   // 1000 × 0.10 + 400 × 0.50 pro Million
        var first = result.judgements().get(0);
        assertEquals(11, first.articleId());
        assertEquals(ClickbaitLevel.CLICKBAIT, first.clickbait());
        assertEquals(ToneLevel.GEFAERBT, first.tone());
        assertEquals(3, first.objectivity());
        assertEquals(List.of("Neugierlücke «Das steckt dahinter»"), first.reasons());
        // Französisch kann das Modell, im Gegensatz zu den Regeln
        assertTrue(result.judgements().get(1).supported());
    }

    @Test
    void fehlendeOderUngueltigeUrteileWerdenNichtErfunden() {
        var s = setup("sk-ant-test", true);
        s.server().expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andExpect(jsonPath("$.thinking.type").value("disabled"))
                .andRespond(withSuccess(response("""
                        {"judgements": [
                          {"id": 11, "clickbait": "SEHR", "tone": "SACHLICH", "objectivity": 9,
                           "opinion_as_news": true, "one_sided": false, "reasons": []}
                        ]}"""), MediaType.APPLICATION_JSON));

        var result = s.judge().judge(ARTICLES);

        var first = result.judgements().get(0);
        assertNull(first.clickbait());
        assertNull(first.objectivity());
        assertEquals("ja", first.opinionAsNewsLabel());
        assertFalse(result.judgements().get(1).supported());
        assertEquals(12, result.judgements().get(1).articleId());
    }

    @Test
    void abbruchUndFehlerAlsLesbareMeldung() {
        var s = setup("sk-ant-test", false);
        s.server().expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andRespond(withSuccess("""
                        {"content": [], "stop_reason": "max_tokens", "usage": {"input_tokens": 5, "output_tokens": 8000}}
                        """, MediaType.APPLICATION_JSON));
        var e = assertThrows(JudgeException.class, () -> s.judge().judge(ARTICLES));
        assertTrue(e.getMessage().contains("max_tokens"));

        var s2 = setup("sk-ant-test", false);
        s2.server().expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andRespond(withStatus(HttpStatusCode.valueOf(401)));
        assertEquals("Anthropic lehnt den API-Schlüssel ab.",
                assertThrows(JudgeException.class, () -> s2.judge().judge(ARTICLES)).getMessage());
    }

    @Test
    void ohneSchluesselAus() {
        var s = setup(" ", false);
        assertFalse(s.judge().available());
        assertThrows(JudgeException.class, () -> s.judge().judge(ARTICLES));
    }

    @Test
    void langeTeaserWerdenGekuerzt() {
        var s = setup("sk-ant-test", false);
        var request = s.judge().request(List.of(new ArticleText(1, "T", "x".repeat(2000), "de")));
        String content = request.messages().get(0).content();
        assertTrue(content.length() < 800, "Länge " + content.length());
        assertTrue(content.contains(" …"));
    }
}
