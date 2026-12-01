package ch.chhex.blickwinkel.llm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import ch.chhex.blickwinkel.config.BlickwinkelProperties;
import ch.chhex.blickwinkel.config.BlickwinkelProperties.Anthropic;
import ch.chhex.blickwinkel.config.BlickwinkelProperties.Llm;
import ch.chhex.blickwinkel.llm.LlmClient.LlmRequest;

class AnthropicClientTest {

    private static BlickwinkelProperties props(String key, boolean disableThinking) {
        var a = new Anthropic(key, "https://api.anthropic.com", "2023-06-01", "claude-haiku-5-5",
                "Claude Haiku 5.5", "low", disableThinking, 8000, 0.10, 0.50);
        return new BlickwinkelProperties(null, null, null, null, new Llm(a), null, null, List.of());
    }

    private record Setup(AnthropicClient client, MockRestServiceServer server) {
    }

    private static Setup setup(String key, boolean disableThinking) {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        return new Setup(new AnthropicClient(builder, props(key, disableThinking), false), server);
    }

    private static final LlmRequest REQUEST = new LlmRequest("System", "Frage",
            Schemas.listOf("items", Map.of("id", Map.of("type", "integer"))));

    @Test
    void schickRichtigeAnfrageUndLiestTextUndVerbrauch() {
        var s = setup("sk-ant-test", false);
        s.server().expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("x-api-key", "sk-ant-test"))
                .andExpect(header("anthropic-version", "2023-06-01"))
                .andExpect(jsonPath("$.model").value("claude-haiku-5-5"))
                .andExpect(jsonPath("$.system").value("System"))
                .andExpect(jsonPath("$.messages[0].content").value("Frage"))
                .andExpect(jsonPath("$.output_config.effort").value("low"))
                .andExpect(jsonPath("$.output_config.format.type").value("json_schema"))
                .andExpect(jsonPath("$.output_config.format.schema.additionalProperties").value(false))
                .andExpect(jsonPath("$.temperature").doesNotExist())
                .andExpect(jsonPath("$.thinking").doesNotExist())
                .andRespond(withSuccess("""
                        {"content": [{"type": "thinking", "thinking": ""}, {"type": "text", "text": "{\\"items\\": []}"}],
                         "stop_reason": "end_turn",
                         "usage": {"input_tokens": 1000, "output_tokens": 400, "cache_read_input_tokens": 0}}
                        """, MediaType.APPLICATION_JSON));

        var r = s.client().complete(REQUEST);

        s.server().verify();
        assertEquals("{\"items\": []}", r.json());
        assertEquals(1000, r.inputTokens());
        assertEquals(400, r.outputTokens());
        assertEquals(0.0003, r.costUsd(), 1e-9);   // 1000 × 0.10 + 400 × 0.50 pro Million
        assertEquals("claude-haiku-5-5/low", s.client().version());
    }

    @Test
    void denkenAusschaltbar() {
        var s = setup("sk-ant-test", true);
        s.server().expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andExpect(jsonPath("$.thinking.type").value("disabled"))
                .andRespond(withSuccess("""
                        {"content": [{"type": "text", "text": "{}"}], "stop_reason": "end_turn"}
                        """, MediaType.APPLICATION_JSON));
        assertEquals("{}", s.client().complete(REQUEST).json());
    }

    @Test
    void abbruchUndFehlerAlsLesbareMeldung() {
        var s = setup("sk-ant-test", false);
        s.server().expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andRespond(withSuccess("""
                        {"content": [], "stop_reason": "max_tokens", "usage": {"input_tokens": 5, "output_tokens": 8000}}
                        """, MediaType.APPLICATION_JSON));
        assertTrue(assertThrows(LlmException.class, () -> s.client().complete(REQUEST)).getMessage()
                .contains("max_tokens"));

        var s2 = setup("sk-ant-test", false);
        s2.server().expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andRespond(withStatus(HttpStatusCode.valueOf(401)));
        assertEquals("Anthropic lehnt den API-Schlüssel ab.",
                assertThrows(LlmException.class, () -> s2.client().complete(REQUEST)).getMessage());
    }

    @Test
    void ohneSchluesselAus() {
        var s = setup(" ", false);
        assertFalse(s.client().available());
        assertThrows(LlmException.class, () -> s.client().complete(REQUEST));
    }
}
