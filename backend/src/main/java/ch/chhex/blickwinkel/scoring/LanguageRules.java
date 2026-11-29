package ch.chhex.blickwinkel.scoring;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Regeln der Sprachanalyse pro Sprache, aus language-rules.yml. {@code version} ist ein
 * Fingerabdruck der Datei: Ändert sie sich, bewertet der Job alle Artikel neu.
 */
public record LanguageRules(String version, Map<String, Rules> languages) {

    /** Kampfbegriffe eines Themas, links bzw. rechts codiert. */
    public record Framing(String topic, List<Term> left, List<Term> right) {
    }

    public record Rules(List<Term> clickbaitPhrases, List<Term> clickbaitTriggers, List<Term> evaluative,
            List<Term> opinion, List<Framing> framing) {
    }

    public LanguageRules {
        languages = Map.copyOf(languages);
    }

    public Rules forLanguage(String language) {
        return language == null ? null : languages.get(language.strip().toLowerCase(java.util.Locale.ROOT));
    }

    /**
     * Aus der geparsten YAML-Struktur ({@code languages: {de: {...}}}). Unbekannte Schlüssel und
     * leere Einträge sind Fehler, damit sich Tippfehler nicht still auswirken.
     */
    @SuppressWarnings("unchecked")
    public static LanguageRules fromMap(String version, Map<String, Object> root) {
        Object langs = root == null ? null : root.get("languages");
        if (!(langs instanceof Map<?, ?> langMap) || langMap.isEmpty()) {
            throw new IllegalStateException("language-rules.yml: Abschnitt «languages» fehlt");
        }
        Map<String, Rules> result = new LinkedHashMap<>();
        for (var e : ((Map<String, Object>) langMap).entrySet()) {
            String lang = e.getKey();
            Map<String, Object> m = map(e.getValue(), lang);
            unknownKeys(m.keySet(), Set.of("clickbait", "evaluative", "opinion", "framing"), lang);
            Map<String, Object> cb = map(m.getOrDefault("clickbait", Map.of()), lang + ".clickbait");
            unknownKeys(cb.keySet(), Set.of("phrases", "triggers"), lang + ".clickbait");
            List<Framing> framing = new ArrayList<>();
            for (var f : map(m.getOrDefault("framing", Map.of()), lang + ".framing").entrySet()) {
                String where = lang + ".framing." + f.getKey();
                Map<String, Object> sides = map(f.getValue(), where);
                unknownKeys(sides.keySet(), Set.of("left", "right"), where);
                framing.add(new Framing(f.getKey(), terms(sides.get("left"), where + ".left"),
                        terms(sides.get("right"), where + ".right")));
            }
            result.put(lang, new Rules(
                    terms(cb.get("phrases"), lang + ".clickbait.phrases"),
                    terms(cb.get("triggers"), lang + ".clickbait.triggers"),
                    terms(m.get("evaluative"), lang + ".evaluative"),
                    terms(m.get("opinion"), lang + ".opinion"),
                    List.copyOf(framing)));
        }
        return new LanguageRules(version, result);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object o, String where) {
        if (o == null) {
            return Map.of();
        }
        if (!(o instanceof Map<?, ?>)) {
            throw new IllegalStateException("language-rules.yml: " + where + " muss eine Gruppe sein");
        }
        return (Map<String, Object>) o;
    }

    private static List<Term> terms(Object o, String where) {
        if (o == null) {
            return List.of();
        }
        if (!(o instanceof List<?> list)) {
            throw new IllegalStateException("language-rules.yml: " + where + " muss eine Liste sein");
        }
        List<Term> result = new ArrayList<>();
        for (Object item : list) {
            if (item == null || item.toString().isBlank()) {
                throw new IllegalStateException("language-rules.yml: leerer Eintrag in " + where);
            }
            result.add(Term.of(item.toString()));
        }
        return List.copyOf(result);
    }

    private static void unknownKeys(Set<String> keys, Set<String> allowed, String where) {
        for (String k : keys) {
            if (!allowed.contains(k)) {
                throw new IllegalStateException("language-rules.yml: unbekannter Schlüssel «" + k + "» in " + where);
            }
        }
    }
}
