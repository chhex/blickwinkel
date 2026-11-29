package ch.chhex.blickwinkel.config;

import java.net.URI;
import java.time.Duration;
import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Alle Einstellungen unter {@code blickwinkel.*}. Die Intervalle der Jobs werden
 * direkt in den {@code @Scheduled}-Annotationen gelesen und fehlen hier deshalb.
 */
@ConfigurationProperties("blickwinkel")
public record BlickwinkelProperties(
        Ingest ingest,
        Embedding embedding,
        Clustering clustering,
        Translation translation,
        List<SourceDefinition> sources) {

    public record Ingest(Duration timeout, int teaserMaxLength, String userAgent) {
    }

    public record Embedding(URI baseUrl, String model, int dimensions, int batchSize) {
    }

    /**
     * {@code copyTitleSimilarity}: ab dieser Trigramm-Ähnlichkeit der Titel gilt ein späterer
     * Artikel einer anderen Quelle in derselben Story als Übernahme (Agentur, Mantelteil).
     * Kalibriert am 29.11.2026: Übernahmen 0.92–1.00, eigene Texte zum selben Ereignis ≤ 0.83.
     */
    public record Clustering(double similarityThreshold, Duration window, int batchSize,
            double copyTitleSimilarity) {
    }

    /**
     * Übersetzung auf Abruf. Ohne {@code deeplApiKey} ist die Funktion aus.
     * {@code deeplBaseUrl} leer = automatisch: Gratis-Schlüssel (enden auf ":fx")
     * gehen an api-free.deepl.com, alle anderen an api.deepl.com.
     */
    public record Translation(String deeplApiKey, String deeplBaseUrl, List<String> targetLanguages) {
    }

    /**
     * Ein Eintrag aus sources.yml: eine Quelle (Redaktion) mit einem oder mehreren Feeds.
     * {@code camp}, {@code ownership} (Standard privat), {@code lean}, {@code leanSource}
     * (Standard eigene), {@code note} und {@code owner} dürfen leer sein. Gültige Werte: siehe
     * {@code source.Ownership}, {@code source.Lean}, {@code source.LeanSource}.
     */
    public record SourceDefinition(
            String code,
            String name,
            String country,
            String language,
            String section,
            List<URI> feedUrls,
            String camp,
            String ownership,
            String lean,
            String leanSource,
            String note,
            String owner) {
    }
}
