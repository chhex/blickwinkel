package ch.chhex.blickwinkel.llm;

import java.util.List;
import java.util.Map;

/** Hilfen für JSON-Schemas und Antworten, gemeinsam für Gutachter und Kategorisierer. */
public final class Schemas {

    private Schemas() {
    }

    /**
     * {@code {"<name>": [ {<properties>}, … ]}}, alle Felder Pflicht. Structured Outputs
     * verlangen additionalProperties=false bei jedem Objekt.
     */
    public static Map<String, Object> listOf(String name, Map<String, Object> itemProperties) {
        Map<String, Object> item = Map.of(
                "type", "object",
                "additionalProperties", false,
                "required", List.copyOf(itemProperties.keySet()),
                "properties", itemProperties);
        return Map.of(
                "type", "object",
                "additionalProperties", false,
                "required", List.of(name),
                "properties", Map.of(name, Map.of("type", "array", "items", item)));
    }

    /** Unbekannte Werte werden null statt eine Ausnahme: lieber «–» als ein erfundenes Urteil. */
    public static <E extends Enum<E>> E enumOrNull(Class<E> type, String value) {
        try {
            return value == null ? null : Enum.valueOf(type, value);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
