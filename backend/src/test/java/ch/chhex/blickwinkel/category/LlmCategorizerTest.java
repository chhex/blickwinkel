package ch.chhex.blickwinkel.category;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

import ch.chhex.blickwinkel.config.BlickwinkelProperties;
import ch.chhex.blickwinkel.config.BlickwinkelProperties.Categorizer;
import ch.chhex.blickwinkel.llm.FakeLlmClient;
import ch.chhex.blickwinkel.llm.LlmClients;

class LlmCategorizerTest {

    private static final List<StoryText> STORIES = List.of(
            new StoryText(1, List.of("Bundesrat erhöht Armeebudget", "Le Conseil fédéral augmente le budget")),
            new StoryText(2, List.of("Trauer um Skilegende")),
            new StoryText(3, List.of("Wetter: Föhnsturm")));

    private static LlmCategorizer categorizer(FakeLlmClient client) {
        var props = new BlickwinkelProperties(null, null, null, null, null, null,
                new Categorizer("fake", 50, 4, 2, null, 2.0, null), List.of());
        return new LlmCategorizer(new LlmClients(List.of(client)), props, new ObjectMapper());
    }

    @Test
    void rubrikUndSensibelProStory() {
        var client = new FakeLlmClient("""
                {"stories": [
                  {"id": 1, "rubrik": "politik", "sensibel": false, "grund": "Militärbudget im Parlament"},
                  {"id": 2, "rubrik": "sport", "sensibel": true, "grund": "Nachruf"},
                  {"id": 3, "rubrik": "wetter", "sensibel": false, "grund": ""},
                  {"id": 99, "rubrik": "politik", "sensibel": false, "grund": "nicht angefragt"}
                ]}""");

        var result = categorizer(client).categorize(STORIES);

        assertEquals(Map.of(
                1L, new StoryCategory(Rubric.POLITIK, false, "Militärbudget im Parlament"),
                2L, new StoryCategory(Rubric.SPORT, true, "Nachruf")), result.categories());
        assertEquals(0.0003, result.costUsd(), 1e-12);
        String user = client.requests.get(0).user();
        assertTrue(user.contains("Le Conseil fédéral augmente le budget"), user);
        assertTrue(client.requests.get(0).schema().toString().contains("unglueck"));
    }

    @Test
    void fehlerUndOhneAnbieter() {
        assertThrows(CategorizerException.class, () -> categorizer(new FakeLlmClient(null)).categorize(STORIES));
        assertThrows(CategorizerException.class, () -> categorizer(new FakeLlmClient("[")).categorize(STORIES));
        var aus = categorizer(new FakeLlmClient("{}", false));
        assertFalse(aus.available());
        assertTrue(aus.categorize(List.of()).categories().isEmpty());
    }
}
