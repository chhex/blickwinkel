package ch.chhex.blickwinkel.llm;

import java.util.Map;

/**
 * Zugang zu einem Sprachmodell-Anbieter (Strategie-Pattern). Kapselt alles Anbieterspezifische:
 * URL, Authentifizierung, Format für erzwungenes JSON und Abrechnung. Gutachter und
 * Kategorisierer kennen nur dieses Interface und wählen den Anbieter per Konfiguration.
 * Weitere Anbieter (OpenAI, Gemini, Mistral …) sind weitere Implementierungen.
 */
public interface LlmClient {

    /** Kurzname des Anbieters, z.B. «anthropic»; so steht er in der Konfiguration. */
    String id();

    /** Für die Anzeige, z.B. «Claude Haiku 5.5». */
    String label();

    /** Modell und Einstellungen, z.B. «claude-haiku-5-5/low»; ändert sich das, wird neu bewertet. */
    String version();

    /** false ohne API-Schlüssel. */
    boolean available();

    /**
     * Eine Anfrage, deren Antwort dem JSON-Schema entspricht.
     *
     * @throws LlmException mit einer lesbaren Meldung, wenn der Anbieter nicht liefert
     */
    LlmResponse complete(LlmRequest request);

    /**
     * @param schema JSON-Schema der Antwort; jedes Objekt mit additionalProperties=false
     */
    record LlmRequest(String system, String user, Map<String, Object> schema) {
    }

    /** Das JSON als Text plus Verbrauch und Kosten in US-Dollar. */
    record LlmResponse(String json, long inputTokens, long outputTokens, double costUsd) {
    }
}
