package ch.chhex.blickwinkel.scoring;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import ch.chhex.blickwinkel.config.BlickwinkelProperties;
import ch.chhex.blickwinkel.llm.LlmClient;
import ch.chhex.blickwinkel.llm.LlmClient.LlmRequest;
import ch.chhex.blickwinkel.llm.LlmClient.LlmResponse;
import ch.chhex.blickwinkel.llm.LlmClients;
import ch.chhex.blickwinkel.llm.LlmException;
import ch.chhex.blickwinkel.llm.Schemas;
import ch.chhex.blickwinkel.scoring.ArticleScorer.ClickbaitLevel;
import ch.chhex.blickwinkel.scoring.ArticleScorer.ToneLevel;

/**
 * Gutachter mit einem Sprachmodell. Welcher Anbieter, bestimmt {@code blickwinkel.judge.provider}
 * (siehe {@link LlmClient}); die ID des Gutachters ist die des Anbieters, z.B. «anthropic».
 * Mehrere Artikel pro Anfrage, Antwort per JSON-Schema, Begründungen auf Deutsch.
 * Kampfbegriffe (Framing) liefert er nicht, die bleiben bei den Regeln.
 */
@Component
public class LlmJudge implements ArticleJudge {

    private static final Logger log = LoggerFactory.getLogger(LlmJudge.class);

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

    private final Optional<LlmClient> client;
    private final String provider;
    private final ObjectMapper json;
    private final int batchSize;

    public LlmJudge(LlmClients clients, BlickwinkelProperties props, ObjectMapper json) {
        var cfg = props.judge();
        this.provider = cfg == null || cfg.provider() == null ? "anthropic" : cfg.provider().trim();
        this.client = clients.get(provider);
        this.json = json;
        this.batchSize = cfg == null || cfg.batchSize() <= 0 ? 25 : cfg.batchSize();
    }

    @Override
    public String id() {
        return provider;
    }

    @Override
    public String label() {
        return client.map(LlmClient::label).orElse(provider);
    }

    @Override
    public String version() {
        return client.map(LlmClient::version).orElse("");
    }

    @Override
    public boolean available() {
        return client.map(LlmClient::available).orElse(false);
    }

    @Override
    public Set<Criterion> criteria() {
        return EnumSet.of(Criterion.CLICKBAIT, Criterion.TONE, Criterion.OBJECTIVITY, Criterion.OPINION_AS_NEWS,
                Criterion.ONE_SIDED);
    }

    public int batchSize() {
        return batchSize;
    }

    @Override
    public JudgeResult judge(List<ArticleText> articles) {
        if (!available()) {
            throw new JudgeException("Gutachter «" + provider + "» ist nicht eingerichtet (API-Schlüssel fehlt).");
        }
        if (articles.isEmpty()) {
            return JudgeResult.free(List.of());
        }
        LlmResponse r;
        try {
            r = client.get().complete(request(articles));
        } catch (LlmException e) {
            throw new JudgeException(e.getMessage(), e);
        }
        return new JudgeResult(parse(r.json(), articles), r.inputTokens(), r.outputTokens(), r.costUsd());
    }

    LlmRequest request(List<ArticleText> articles) {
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
        try {
            return new LlmRequest(SYSTEM_PROMPT,
                    "Beurteile diese " + articles.size() + " Artikel:\n" + json.writeValueAsString(items), schema());
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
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
        return Schemas.listOf("judgements", props);
    }

    /** Genau ein Urteil pro Artikel, in der Reihenfolge der Eingabe; fehlende = nicht bewertet. */
    List<Judgement> parse(String text, List<ArticleText> articles) {
        Output output;
        try {
            output = json.readValue(text, Output.class);
        } catch (JsonProcessingException e) {
            throw new JudgeException("Antwort des Modells ist kein gültiges JSON.", e);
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
            result.add(new Judgement(a.id(), true, Schemas.enumOrNull(ClickbaitLevel.class, i.clickbait()),
                    Schemas.enumOrNull(ToneLevel.class, i.tone()),
                    i.objectivity() == null || i.objectivity() < 1 || i.objectivity() > 5 ? null : i.objectivity(),
                    i.opinionAsNews(), i.oneSided(), 0, 0, i.reasons()));
        }
        if (missing > 0) {
            log.warn("{}: {} von {} Artikeln ohne Urteil", provider, missing, articles.size());
        }
        return result;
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
