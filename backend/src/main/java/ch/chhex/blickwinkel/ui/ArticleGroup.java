package ch.chhex.blickwinkel.ui;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import ch.chhex.blickwinkel.source.SourceCatalog;
import ch.chhex.blickwinkel.story.LeanDistribution;
import ch.chhex.blickwinkel.story.StoryQueryService.StoryArticle;

/**
 * Artikel einer Quelle im Story-Detail: der erste steht an seinem Platz in der Zeitfolge,
 * die weiteren (z.B. stündliche Updates von Infobae) eingeklappt darunter. So muss man
 * sich nicht durch die Vielschreiber wühlen, und «wer zuerst» bleibt sichtbar.
 */
public record ArticleGroup(StoryArticle first, List<StoryArticle> more) {

    public ArticleGroup {
        more = List.copyOf(more);
    }

    /**
     * Gruppiert nach Quelle; Reihenfolge der Gruppen = Zeitpunkt ihres ersten Artikels.
     * Erwartet die Artikel in zeitlicher Reihenfolge (so liefert sie die Abfrage).
     */
    public static List<ArticleGroup> of(List<StoryArticle> chronological) {
        Map<String, List<StoryArticle>> bySource = new LinkedHashMap<>();
        for (StoryArticle a : chronological) {
            bySource.computeIfAbsent(a.sourceCode(), k -> new ArrayList<>()).add(a);
        }
        return bySource.values().stream()
                .map(list -> new ArticleGroup(list.get(0), list.subList(1, list.size())))
                .toList();
    }

    /** Anzahl Stimmen: Quellen mit mindestens einem eigenen (nicht übernommenen) Artikel. */
    public static long voices(List<StoryArticle> articles) {
        return voiceSources(articles).size();
    }

    /** Stimmen nach Ausrichtung ihrer Quelle, wie in der Übersicht (dort per SQL gezählt). */
    public static LeanDistribution distribution(List<StoryArticle> articles, SourceCatalog.Snapshot catalog) {
        return LeanDistribution.of(voiceSources(articles).stream().map(c -> catalog.of(c).lean()).toList());
    }

    private static List<String> voiceSources(List<StoryArticle> articles) {
        return articles.stream().filter(a -> !a.copy()).map(StoryArticle::sourceCode).distinct().toList();
    }
}
