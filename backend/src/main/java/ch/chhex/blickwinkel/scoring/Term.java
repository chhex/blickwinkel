package ch.chhex.blickwinkel.scoring;

import java.util.Arrays;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Ein Eintrag aus language-rules.yml. Mit * am Ende ein Wortanfang («skandal*»), sonst das
 * ganze Wort bzw. die ganze Wendung. Wortgrenzen über Buchstaben und Ziffern, damit
 * «irre» nicht in «Irreführung» trifft und Bindestriche als Grenze gelten.
 */
record Term(String raw, Pattern pattern) {

    private static final String NOT_BEFORE = "(?<![\\p{L}\\p{N}])";
    private static final String NOT_AFTER = "(?![\\p{L}\\p{N}])";

    static Term of(String raw) {
        String t = raw.strip();
        boolean prefix = t.endsWith("*");
        String body = TextNorm.normalize(prefix ? t.substring(0, t.length() - 1) : t);
        if (body.isEmpty()) {
            throw new IllegalArgumentException("leerer Eintrag");
        }
        String quoted = Arrays.stream(body.split(" ")).map(Pattern::quote).collect(Collectors.joining("\\s+"));
        String regex = NOT_BEFORE + quoted + (prefix ? "[\\p{L}\\p{N}]*" : NOT_AFTER);
        return new Term(t, Pattern.compile(regex));
    }

    boolean in(String normalizedText) {
        return pattern.matcher(normalizedText).find();
    }

    /** Für die Begründung: «skandal…» bei Wortanfängen, sonst wie eingetragen. */
    String display() {
        return raw.endsWith("*") ? raw.substring(0, raw.length() - 1) + "…" : raw;
    }
}
