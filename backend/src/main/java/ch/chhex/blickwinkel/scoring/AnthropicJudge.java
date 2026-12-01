package ch.chhex.blickwinkel.scoring;

import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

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
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import ch.chhex.blickwinkel.config.BlickwinkelProperties;
import ch.chhex.blickwinkel.scoring.ArticleScorer.ClickbaitLevel;
import ch.chhex.blickwinkel.scoring.ArticleScorer.ToneLevel;

/**
 * Gutachter mit Claude über die Messages API ({@code POST /v1/messages}), ohne SDK, analog zum
 * DeepL-Client. Mehrere Artikel pro Anfrage; die Antwort ist per JSON-Schema erzwungen
 * (Structured Outputs), Begründungen auf Deutsch. Ohne API-Schlüssel ist er aus.
 *
 * <p>Bewusst nicht gesetzt: temperature/top_p (bei den aktuellen Modellen nicht erlaubt).
 * Kampfbegriffe (Framing) liefert er nicht, die bleiben bei den Regeln.</p>
 */
@Component
public class AnthropicJudge implements ArticleJudge {

    private static final Logger log = LoggerFactory.getLogger(AnthropicJudge.class);

    public static final String ID = "anthropic";

    /** Lange Teaser kürzen: für die Beurteilung reicht der Anfang, und es spart Tokens. */
    static final int TEASER_MAX = 600;

    static final String SYSTEM_PROMPT = """
            Du bist Medienanalyst und beurteilst Nachrichtenartikel nur anhand von Titel und Teaser.
            Die Artikel sind auf Deutsch, Englisch, Spanisch oder Französisch; beurteile sie in ihrer
            Originalsprache, schreibe die Begründungen aber immer auf Deutsch.

            Kriterien pro Artikel:
            - clickbait: KEIN, LEICHT oder CLICKBAIT. Clickbait heisst: Der Titel hält Information
              zurück oder übertreibt, um einen Klick zu erzwingen (Neugierlücke, «Das steckt dahinter»,
              Superlative, Alarmismus). Ein klarer, informativer Titel ist KEIN Clickbait, auch wenn
              das Thema dramatisch ist.
            - tone: SACHLICH, GEFAERBT oder WERTEND. Beurteilt die Wortwahl des Textes selbst, nicht
              das Thema und nicht wörtliche Zitate von Beteiligten.
            - objectivity: 1 bis 5. 5 = sachlich und ausgewogen, 3 = erkennbare Haltung,
              1 = einseitig und meinungsgetrieben.
            - opinion_as_news: true, wenn der Text wie eine Nachricht auftritt, aber eine Meinung
              oder Bewertung der Redaktion transportiert. Klar gekennzeichnete Kommentare sind false.
            - one_sided: true, wenn erkennbar nur eine Seite eines Konflikts zu Wort kommt oder
              dargestellt wird. Aus Titel und Teaser oft nicht erkennbar: dann false.
            - reasons: 0 bis 3 kurze Begründungen auf Deutsch, je höchstens 15 Wörter, mit dem
              auslösenden Wort oder Satzteil in «». Bei sachlichen Artikeln ohne Auffälligkeiten leer.

            Sei zurückhaltend: Im Zweifel die mildere Stufe. Gib für jede id genau ein Urteil zurück.
            """;

    private final RestClient rest;
    private final ObjectMapper json;
    private final BlickwinkelProperties.Anthropic cfg;
    private final boolean configured;

    @Autowired
    public AnthropicJudge(RestClient.Builder builder, BlickwinkelProperties props, ObjectMapper json) {
        this(builder, props, json, true);
    }

    /** {@code withTimeouts=false} nur für Tests, damit ein Mock-Server den Request-Factory behält. */
    AnthropicJudge(RestClient.Builder builder, BlickwinkelProperties props, ObjectMapper json, boolean withTimeouts) {
        this.cfg = props.judge() == null ? null : props.judge().anthropic();
        this.json = json;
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

    @Override
    public Set<Criterion> criteria() {
        return EnumSet.of(Criterion.CLICKBAIT, Criterion.TONE, Criterion.OBJECTIVITY, Criterion.OPINION_AS_NEWS,
                Criterion.ONE_SIDED);
    }

    public int batchSize() {
        return cfg == null || cfg.batchSize() <= 0 ? 25 : cfg.batchSize();
    }

    /** Kosten in US-Dollar für den angegebenen Verbrauch. */
    public double cost(long inputTokens, long outputTokens) {
        if (cfg == null) {
            return 0;
        }
        return (inputTokens * cfg.inputPricePerMtok() + outputTokens * cfg.outputPricePerMtok()) / 1_000_000.0;
    }

    @Override
    public JudgeResult judge(List<ArticleText> articles) {
        if (!configured) {
            throw new JudgeException("Anthropic-Gutachter ist nicht eingerichtet (ANTHROPIC_API_KEY fehlt).");
        }
        if (articles.isEmpty()) {
            return JudgeResult.free(List.of());
        }
        MessagesResponse response;
        try {
            response = rest.post()
                    .uri("/v1/messages")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(request(articles))
                    .retrieve()
                    .body(MessagesResponse.class);
        } catch (RestClientResponseException e) {
            log.warn("Anthropic HTTP {}: {}", e.getStatusCode().value(), e.getResponseBodyAsString());
            throw new JudgeException(message(e.getStatusCode().value()), e);
        } catch (RestClientException e) {
            throw new JudgeException("Anthropic ist nicht erreichbar.", e);
        }
        if (response == null) {
            throw new JudgeException("Anthropic lieferte eine leere Antwort.");
        }
        long in = response.usage() == null ? 0 : response.usage().total();
        long out = response.usage() == null ? 0 : response.usage().outputTokens();
        if ("refusal".equals(response.stopReason())) {
            throw new JudgeException("Claude hat die Bewertung abgelehnt (stop_reason refusal).");
        }
        if ("max_tokens".equals(response.stopReason())) {
            throw new JudgeException("Antwort abgeschnitten (max_tokens zu klein für " + articles.size()
                    + " Artikel).");
        }
        return new JudgeResult(parse(text(response), articles), in, out, cost(in, out));
    }

    MessagesRequest request(List<ArticleText> articles) {
        List<Map<String, Object>> items = new ArrayList<>();
        for (ArticleText a : articles) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", a.id());
            m.put("sprache", a.language());
            m.put("titel", a.title());
            if (a.teaser() != null && !a.teaser().isBlank()) {
                m.put("teaser", a.teaser().length() > TEASER_MAX ? a.teaser().substring(0, TEASER_MAX) + " …" : a.teaser());
            }
            items.add(m);
        }
        String content;
        try {
            content = "Beurteile diese " + articles.size() + " Artikel:\n" + json.writeValueAsString(items);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
        Map<String, Object> outputConfig = new LinkedHashMap<>();
        if (cfg.effort() != null && !cfg.effort().isBlank()) {
            outputConfig.put("effort", cfg.effort());
        }
        outputConfig.put("format", Map.of("type", "json_schema", "schema", schema()));
        return new MessagesRequest(cfg.model(), cfg.maxTokens() > 0 ? cfg.maxTokens() : 8000, SYSTEM_PROMPT,
                List.of(new Message("user", content)), outputConfig,
                cfg.disableThinking() ? Map.of("type", "disabled") : null);
    }

    /** Das Antwortformat. Structured Outputs verlangen additionalProperties=false überall. */
    static Map<String, Object> schema() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("id", Map.of("type", "integer"));
        props.put("clickbait", Map.of("type", "string", "enum", List.of("KEIN", "LEICHT", "CLICKBAIT")));
        props.put("tone", Map.of("type", "string", "enum", List.of("SACHLICH", "GEFAERBT", "WERTEND")));
        props.put("objectivity", Map.of("type", "integer", "enum", List.of(1, 2, 3, 4, 5)));
        props.put("opinion_as_news", Map.of("type", "boolean"));
        props.put("one_sided", Map.of("type", "boolean"));
        props.put("reasons", Map.of("type", "array", "items", Map.of("type", "string")));
        Map<String, Object> item = Map.of(
                "type", "object",
                "additionalProperties", false,
                "required", List.copyOf(props.keySet()),
                "properties", props);
        return Map.of(
                "type", "object",
                "additionalProperties", false,
                "required", List.of("judgements"),
                "properties", Map.of("judgements", Map.of("type", "array", "items", item)));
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
        throw new JudgeException("Anthropic lieferte keinen Text (stop_reason " + response.stopReason() + ").");
    }

    /** Genau ein Urteil pro Artikel, in der Reihenfolge der Eingabe; fehlende = nicht bewertet. */
    List<Judgement> parse(String text, List<ArticleText> articles) {
        Output output;
        try {
            output = json.readValue(text, Output.class);
        } catch (JsonProcessingException e) {
            throw new JudgeException("Antwort von Anthropic ist kein gültiges JSON.", e);
        }
        Map<Long, Item> byId = new HashMap<>();
        if (output.judgements() != null) {
            for (Item i : output.judgements()) {
                byId.putIfAbsent(i.id(), i);
            }
        }
        List<Judgement> result = new ArrayList<>(articles.size());
        int missing = 0;
        for (ArticleText a : articles) {
            Item i = byId.get(a.id());
            if (i == null) {
                missing++;
                result.add(Judgement.unsupported(a.id()));
                continue;
            }
            result.add(new Judgement(a.id(), true, enumOrNull(ClickbaitLevel.class, i.clickbait()),
                    enumOrNull(ToneLevel.class, i.tone()),
                    i.objectivity() == null || i.objectivity() < 1 || i.objectivity() > 5 ? null : i.objectivity(),
                    i.opinionAsNews(), i.oneSided(), 0, 0, i.reasons()));
        }
        if (missing > 0) {
            log.warn("Anthropic: {} von {} Artikeln ohne Urteil", missing, articles.size());
        }
        return result;
    }

    private static <E extends Enum<E>> E enumOrNull(Class<E> type, String value) {
        try {
            return value == null ? null : Enum.valueOf(type, value);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    static String message(int status) {
        return switch (status) {
            case 400 -> "Anthropic lehnt die Anfrage ab (HTTP 400, Details im Log).";
            case 401 -> "Anthropic lehnt den API-Schlüssel ab.";
            case 403 -> "Der API-Schlüssel hat keine Berechtigung (HTTP 403).";
            case 404 -> "Modell nicht gefunden (HTTP 404), Konfiguration prüfen.";
            case 429 -> "Zu viele Anfragen oder Ausgabenlimit erreicht (HTTP 429).";
            case 529 -> "Anthropic ist überlastet (HTTP 529), später nochmals versuchen.";
            default -> "Bewertung fehlgeschlagen (Anthropic HTTP " + status + ").";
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

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Output(List<Item> judgements) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Item(
            long id,
            String clickbait,
            String tone,
            Integer objectivity,
            @JsonProperty("opinion_as_news") Boolean opinionAsNews,
            @JsonProperty("one_sided") Boolean oneSided,
            List<String> reasons) {
    }
}
