package ch.chhex.blickwinkel.ui;

import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;

import ch.chhex.blickwinkel.source.Lean;
import ch.chhex.blickwinkel.story.StoryQueryService.StoryArticle;

/**
 * Filter für die Artikel im Story-Detail: Quelle, Sprache, Land.
 *
 * <p>Innerhalb eines Merkmals gilt ODER (NZZ oder SRF), zwischen den Merkmalen UND
 * (Sprache de und Land CH). Ein leeres Merkmal schränkt nicht ein. Dazu optional eine
 * {@code richtung}: nur Quellen mit dieser Ausrichtung (Klick auf den Verteilungsbalken). Gefiltert wird in
 * Java: Eine Story hat selten mehr als ein paar Dutzend Artikel, und für die Auswahl
 * (welche Quellen kommen überhaupt vor) braucht es ohnehin die ungefilterte Liste.</p>
 */
public record ArticleFilter(Set<String> quellen, Set<String> sprachen, Set<String> laender, Lean richtung) {

    public static final ArticleFilter NONE = new ArticleFilter(Set.of(), Set.of(), Set.of(), null);

    /** Eine wählbare Ausprägung mit Anzahl Artikel, z.B. NZZ (2). */
    public record Option(String code, String label, long count) {
    }

    /** Was in einer Story vorkommt. Ein Merkmal mit nur einer Ausprägung bietet das UI nicht an. */
    public record Facets(List<Option> quellen, List<Option> sprachen, List<Option> laender) {

        /** Welche Merkmale wählbar sind, z.B. «Quelle, Sprache»; für die eingeklappte Filterzeile. */
        public String names() {
            List<String> n = new java.util.ArrayList<>();
            if (quellen.size() > 1) {
                n.add("Quelle");
            }
            if (sprachen.size() > 1) {
                n.add("Sprache");
            }
            if (laender.size() > 1) {
                n.add("Land");
            }
            return String.join(", ", n);
        }
    }

    public ArticleFilter {
        quellen = Set.copyOf(quellen);
        sprachen = Set.copyOf(sprachen);
        laender = Set.copyOf(laender);
    }

    /** Aus URL-Parametern; leere Werte fallen weg, Schreibweise wie in der Datenbank. */
    public static ArticleFilter of(Collection<String> quellen, Collection<String> sprachen,
            Collection<String> laender) {
        return of(quellen, sprachen, laender, null);
    }

    /** Wie oben, dazu die Richtung, z.B. «mitte-links»; unbekannt oder leer = keine. */
    public static ArticleFilter of(Collection<String> quellen, Collection<String> sprachen,
            Collection<String> laender, String richtung) {
        Lean lean;
        try {
            lean = Lean.parse(richtung);
        } catch (IllegalArgumentException e) {
            lean = null;
        }
        return new ArticleFilter(
                clean(quellen, false),
                clean(sprachen, false),
                clean(laender, true),
                lean);
    }

    public boolean isEmpty() {
        return quellen.isEmpty() && sprachen.isEmpty() && laender.isEmpty() && richtung == null;
    }

    /** Code der Richtung für URL und Formular, z.B. «mitte-links»; leer ohne Richtung. */
    public String richtungCode() {
        return code(richtung);
    }

    /** Wie die Richtung im Formular steht: Name in Kleinbuchstaben, «_» als «-». */
    public static String code(Lean lean) {
        return lean == null ? "" : lean.name().toLowerCase(Locale.ROOT).replace('_', '-');
    }

    /**
     * @param leanOf Ausrichtung der Quelle zu einem Quellen-Code (aus dem Quellenkatalog)
     */
    public boolean matches(StoryArticle a, Function<String, Lean> leanOf) {
        return accepts(quellen, a.sourceCode())
                && accepts(sprachen, a.language())
                && accepts(laender, a.country())
                && (richtung == null || richtung == leanOf.apply(a.sourceCode()));
    }

    /** Behält die Reihenfolge der Eingabe. */
    public List<StoryArticle> apply(List<StoryArticle> articles, Function<String, Lean> leanOf) {
        return isEmpty() ? articles : articles.stream().filter(a -> matches(a, leanOf)).toList();
    }

    /** Ohne Quellenkatalog: eine gesetzte Richtung trifft dann nichts. */
    public List<StoryArticle> apply(List<StoryArticle> articles) {
        return apply(articles, code -> null);
    }

    public static Facets facets(List<StoryArticle> articles) {
        return new Facets(
                options(articles, StoryArticle::sourceCode, StoryArticle::source),
                options(articles, StoryArticle::language, a -> a.language().toUpperCase(Locale.ROOT)),
                options(articles, StoryArticle::country, StoryArticle::country));
    }

    private static List<Option> options(List<StoryArticle> articles, Function<StoryArticle, String> code,
            Function<StoryArticle, String> label) {
        Map<String, Option> byCode = new LinkedHashMap<>();
        for (StoryArticle a : articles) {
            String c = code.apply(a);
            if (c != null) {
                byCode.merge(c, new Option(c, label.apply(a), 1),
                        (x, y) -> new Option(x.code(), x.label(), x.count() + 1));
            }
        }
        return byCode.values().stream()
                .sorted(Comparator.comparing(Option::label, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    private static boolean accepts(Set<String> wanted, String value) {
        return wanted.isEmpty() || (value != null && wanted.contains(value));
    }

    private static Set<String> clean(Collection<String> values, boolean upper) {
        if (values == null) {
            return Set.of();
        }
        return values.stream()
                .filter(v -> v != null && !v.isBlank())
                .map(String::strip)
                .map(v -> upper ? v.toUpperCase(Locale.ROOT) : v.toLowerCase(Locale.ROOT))
                .collect(Collectors.toCollection(TreeSet::new));
    }
}
