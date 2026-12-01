package ch.chhex.blickwinkel.category;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import ch.chhex.blickwinkel.config.BlickwinkelProperties;
import ch.chhex.blickwinkel.llm.LlmClient;
import ch.chhex.blickwinkel.llm.LlmClient.LlmRequest;
import ch.chhex.blickwinkel.llm.LlmClient.LlmResponse;
import ch.chhex.blickwinkel.llm.LlmClients;
import ch.chhex.blickwinkel.llm.LlmException;
import ch.chhex.blickwinkel.llm.Schemas;

/**
 * Kategorisiert Stories mit einem Sprachmodell; Anbieter per {@code blickwinkel.categorizer.provider}.
 * Pro Story gehen einige Titel aus verschiedenen Quellen hinaus, weil ein einzelner Titel oft
 * mehrdeutig ist («Federer: das Ende einer Ära»).
 */
@Component
public class LlmCategorizer implements StoryCategorizer {

    private static final Logger log = LoggerFactory.getLogger(LlmCategorizer.class);

    static final String SYSTEM_PROMPT = """
            Du ordnest Nachrichten-Stories einer Rubrik zu. Eine Story ist ein Ereignis, über das
            mehrere Medien berichten; du siehst einige ihrer Titel in verschiedenen Sprachen.

            Rubriken (rubrik):
            - politik: Regierungen, Parlamente, Wahlen, Parteien, Diplomatie, Krieg und Konflikte, Justizpolitik
            - wirtschaft: Unternehmen, Märkte, Konjunktur, Arbeitsmarkt, Finanzen, Handel
            - gesellschaft: Migration, Bildung, Gesundheitswesen, Religion, Gleichstellung, Klima- und
              Umweltdebatten, Verkehr, soziale Fragen
            - sport: Wettkämpfe, Sportler, Vereine, Transfers, auch Sportpolitik und Doping
            - kultur: Film, Musik, Literatur, Kunst, Medien, Unterhaltung, Prominente
            - wissenschaft: Forschung, Technik, Raumfahrt, Medizinforschung, Digitales, KI
            - unglueck: Unfälle, Naturkatastrophen, Brände, Verbrechen, Anschläge, Prozesse um Verbrechen
            - vermischtes: alles andere, z.B. Wetter, Kurioses, Ratgeber

            Wähle die Rubrik, um die es im Kern geht. Ein Anschlag, über den vor allem politisch
            gestritten wird, ist politik; ein Unglück mit Rücktrittsforderungen ebenfalls.

            sensibel (true/false): true, wenn Anteilnahme im Vordergrund steht: Tod oder Nachruf
            einer bekannten Person, Unglück oder Katastrophe mit Opfern, Gewalttat aus Sicht der
            Opfer, Suizid. false, wenn die politische, juristische oder gesellschaftliche Debatte
            im Vordergrund steht, auch wenn der Anlass tragisch war.

            grund: ein kurzer Satz auf Deutsch, höchstens 12 Wörter, warum diese Rubrik und ggf. sensibel.

            Gib für jede id genau ein Ergebnis zurück.
            """;

    private final Optional<LlmClient> client;
    private final String provider;
    private final ObjectMapper json;

    public LlmCategorizer(LlmClients clients, BlickwinkelProperties props, ObjectMapper json) {
        var cfg = props.categorizer();
        this.provider = cfg == null || cfg.provider() == null ? "anthropic" : cfg.provider().trim();
        this.client = clients.get(provider);
        this.json = json;
    }

    @Override
    public String id() {
        return provider;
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
    public Result categorize(List<StoryText> stories) {
        if (stories.isEmpty()) {
            return new Result(Map.of(), 0, 0, 0);
        }
        if (!available()) {
            throw new CategorizerException("Kategorisierer «" + provider + "» ist nicht eingerichtet.", null);
        }
        LlmResponse r;
        try {
            r = client.get().complete(request(stories));
        } catch (LlmException e) {
            throw new CategorizerException(e.getMessage(), e);
        }
        return new Result(parse(r.json(), stories), r.inputTokens(), r.outputTokens(), r.costUsd());
    }

    LlmRequest request(List<StoryText> stories) {
        List<Map<String, Object>> items = new ArrayList<>();
        for (StoryText s : stories) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", s.storyId());
            m.put("titel", s.titles());
            items.add(m);
        }
        try {
            return new LlmRequest(SYSTEM_PROMPT,
                    "Ordne diese " + stories.size() + " Stories zu:\n" + json.writeValueAsString(items), schema());
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    static Map<String, Object> schema() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("id", Map.of("type", "integer"));
        props.put("rubrik", Map.of("type", "string", "enum",
                Arrays.stream(Rubric.values()).map(Rubric::code).toList()));
        props.put("sensibel", Map.of("type", "boolean"));
        props.put("grund", Map.of("type", "string"));
        return Schemas.listOf("stories", props);
    }

    /** Nur Stories, die angefragt wurden und eine gültige Rubrik haben; der Rest bleibt offen. */
    Map<Long, StoryCategory> parse(String text, List<StoryText> stories) {
        Output output;
        try {
            output = json.readValue(text, Output.class);
        } catch (JsonProcessingException e) {
            throw new CategorizerException("Antwort des Modells ist kein gültiges JSON.", e);
        }
        Set<Long> asked = stories.stream().map(StoryText::storyId).collect(Collectors.toSet());
        Map<Long, StoryCategory> result = new HashMap<>();
        if (output.stories() != null) {
            for (Item i : output.stories()) {
                if (!asked.contains(i.id()) || result.containsKey(i.id())) {
                    continue;
                }
                StoryCategory c = StoryCategory.of(i.rubrik(), i.sensibel(), blankToNull(i.grund()));
                if (c != null) {
                    result.put(i.id(), c);
                }
            }
        }
        if (result.size() < stories.size()) {
            log.warn("{}: {} von {} Stories ohne gültige Rubrik", provider, stories.size() - result.size(),
                    stories.size());
        }
        return result;
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Output(List<Item> stories) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Item(long id, String rubrik, Boolean sensibel, String grund) {
    }
}
