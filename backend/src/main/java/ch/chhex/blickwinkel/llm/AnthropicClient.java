package ch.chhex.blickwinkel.llm;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import ch.chhex.blickwinkel.config.BlickwinkelProperties;

/**
 * Claude über die Messages API ({@code POST /v1/messages}), ohne SDK, analog zum DeepL-Client.
 * Antwort per JSON-Schema erzwungen (Structured Outputs, {@code output_config.format}).
 * Bewusst nicht gesetzt: temperature/top_p (bei den aktuellen Modellen nicht erlaubt).
 * Ohne API-Schlüssel ist der Client aus.
 */
@Component
public class AnthropicClient implements LlmClient {

    private static final Logger log = LoggerFactory.getLogger(AnthropicClient.class);

    public static final String ID = "anthropic";

    private final RestClient rest;
    private final BlickwinkelProperties.Anthropic cfg;
    private final boolean configured;

    @Autowired
    public AnthropicClient(RestClient.Builder builder, BlickwinkelProperties props) {
        this(builder, props, true);
    }

    /** {@code withTimeouts=false} nur für Tests, damit ein Mock-Server den Request-Factory behält. */
    AnthropicClient(RestClient.Builder builder, BlickwinkelProperties props, boolean withTimeouts) {
        this.cfg = props.llm() == null ? null : props.llm().anthropic();
        String key = cfg == null ? null : cfg.apiKey();
        this.configured = key != null && !key.isBlank();
        if (withTimeouts) {
            var requestFactory = new SimpleClientHttpRequestFactory();
            requestFactory.setConnectTimeout(Duration.ofSeconds(10));
            // 25 Artikel mit Begründungen: typischerweise 10–30 s
            requestFactory.setReadTimeout(Duration.ofSeconds(90));
            builder.requestFactory(requestFactory);
        }
        builder.baseUrl(cfg == null || cfg.baseUrl() == null ? "https://api.anthropic.com" : cfg.baseUrl().trim());
        if (configured) {
            builder.defaultHeader("x-api-key", key.trim());
        }
        builder.defaultHeader("anthropic-version",
                cfg == null || cfg.apiVersion() == null ? "2023-06-01" : cfg.apiVersion());
        this.rest = builder.build();
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public String label() {
        return cfg == null || cfg.label() == null ? "Claude" : cfg.label();
    }

    @Override
    public String version() {
        return cfg == null ? "" : cfg.model() + "/" + cfg.effort();
    }

    @Override
    public boolean available() {
        return configured;
    }

    /** Kosten in US-Dollar für den angegebenen Verbrauch. */
    double cost(long inputTokens, long outputTokens) {
        if (cfg == null) {
            return 0;
        }
        return (inputTokens * cfg.inputPricePerMtok() + outputTokens * cfg.outputPricePerMtok()) / 1_000_000.0;
    }

    @Override
    public LlmResponse complete(LlmRequest request) {
        if (!configured) {
            throw new LlmException("Anthropic ist nicht eingerichtet (ANTHROPIC_API_KEY fehlt).");
        }
        MessagesResponse response;
        try {
            response = rest.post()
                    .uri("/v1/messages")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body(request))
                    .retrieve()
                    .body(MessagesResponse.class);
        } catch (RestClientResponseException e) {
            log.warn("Anthropic HTTP {}: {}", e.getStatusCode().value(), e.getResponseBodyAsString());
            throw new LlmException(message(e.getStatusCode().value()), e);
        } catch (RestClientException e) {
            throw new LlmException("Anthropic ist nicht erreichbar.", e);
        }
        if (response == null) {
            throw new LlmException("Anthropic lieferte eine leere Antwort.");
        }
        if ("refusal".equals(response.stopReason())) {
            throw new LlmException("Claude hat die Anfrage abgelehnt (stop_reason refusal).");
        }
        if ("max_tokens".equals(response.stopReason())) {
            throw new LlmException("Antwort abgeschnitten (max_tokens zu klein).");
        }
        long in = response.usage() == null ? 0 : response.usage().total();
        long out = response.usage() == null ? 0 : response.usage().outputTokens();
        return new LlmResponse(text(response), in, out, cost(in, out));
    }

    MessagesRequest body(LlmRequest request) {
        Map<String, Object> outputConfig = new LinkedHashMap<>();
        if (cfg.effort() != null && !cfg.effort().isBlank()) {
            outputConfig.put("effort", cfg.effort());
        }
        outputConfig.put("format", Map.of("type", "json_schema", "schema", request.schema()));
        return new MessagesRequest(cfg.model(), cfg.maxTokens() > 0 ? cfg.maxTokens() : 8000, request.system(),
                List.of(new Message("user", request.user())), outputConfig,
                cfg.disableThinking() ? Map.of("type", "disabled") : null);
    }

    /** Das JSON steckt als Text im ersten Block vom Typ «text» (Denk-Blöcke überspringen). */
    static String text(MessagesResponse response) {
        if (response.content() != null) {
            for (ContentBlock b : response.content()) {
                if ("text".equals(b.type()) && b.text() != null) {
                    return b.text();
                }
            }
        }
        throw new LlmException("Anthropic lieferte keinen Text (stop_reason " + response.stopReason() + ").");
    }

    static String message(int status) {
        return switch (status) {
            case 400 -> "Anthropic lehnt die Anfrage ab (HTTP 400, Details im Log).";
            case 401 -> "Anthropic lehnt den API-Schlüssel ab.";
            case 403 -> "Der API-Schlüssel hat keine Berechtigung (HTTP 403).";
            case 404 -> "Modell nicht gefunden (HTTP 404), Konfiguration prüfen.";
            case 429 -> "Zu viele Anfragen oder Ausgabenlimit erreicht (HTTP 429).";
            case 529 -> "Anthropic ist überlastet (HTTP 529), später nochmals versuchen.";
            default -> "Anfrage fehlgeschlagen (Anthropic HTTP " + status + ").";
        };
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record MessagesRequest(
            String model,
            @JsonProperty("max_tokens") int maxTokens,
            String system,
            List<Message> messages,
            @JsonProperty("output_config") Map<String, Object> outputConfig,
            Map<String, Object> thinking) {
    }

    record Message(String role, String content) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record MessagesResponse(
            List<ContentBlock> content,
            @JsonProperty("stop_reason") String stopReason,
            Usage usage) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record ContentBlock(String type, String text) {
    }

    /** Eingabe-Tokens inkl. Cache, damit die Kosten nicht zu tief geschätzt werden. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record Usage(
            @JsonProperty("input_tokens") long inputTokens,
            @JsonProperty("output_tokens") long outputTokens,
            @JsonProperty("cache_creation_input_tokens") Long cacheCreation,
            @JsonProperty("cache_read_input_tokens") Long cacheRead) {

        long total() {
            return inputTokens + (cacheCreation == null ? 0 : cacheCreation) + (cacheRead == null ? 0 : cacheRead);
        }
    }
}
