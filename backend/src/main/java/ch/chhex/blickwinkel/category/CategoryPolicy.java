package ch.chhex.blickwinkel.category;

import java.util.Collection;
import java.util.EnumSet;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Bei welchen Stories die Sprachanalyse angezeigt wird. Bei Sport, Kultur oder Vermischtem
 * gehört emotionale Sprache zum Genre, und bei Todesfällen oder Unglücken wirkt ein
 * «wertend»-Badge pietätlos. Ohne Kategorie (kein Anbieter, Einzelmeldung, noch nicht
 * kategorisiert) bleibt alles sichtbar wie bisher.
 */
public record CategoryPolicy(Set<Rubric> judged) {

    /** Politik, Wirtschaft, Gesellschaft, Wissenschaft, Unglück. */
    public static final CategoryPolicy DEFAULT = new CategoryPolicy(EnumSet.of(Rubric.POLITIK, Rubric.WIRTSCHAFT,
            Rubric.GESELLSCHAFT, Rubric.WISSENSCHAFT, Rubric.UNGLUECK));

    public CategoryPolicy {
        judged = judged.isEmpty() ? EnumSet.noneOf(Rubric.class) : EnumSet.copyOf(judged);
    }

    /** Aus der Konfiguration (Codes); null = Standard, unbekannte Codes fallen weg. */
    public static CategoryPolicy of(Collection<String> codes) {
        if (codes == null) {
            return DEFAULT;
        }
        return new CategoryPolicy(codes.stream().map(Rubric::fromCode).flatMap(java.util.Optional::stream)
                .collect(Collectors.toSet()));
    }

    public boolean languageShown(StoryCategory c) {
        return c == null || (judged.contains(c.rubric()) && !c.sensitive());
    }

    /** Für SQL: Codes mit Komma getrennt, z.B. «politik,wirtschaft». */
    public String judgedCodes() {
        return judged.stream().map(Rubric::code).collect(Collectors.joining(","));
    }
}
