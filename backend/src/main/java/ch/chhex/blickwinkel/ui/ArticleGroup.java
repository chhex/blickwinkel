package ch.chhex.blickwinkel.ui;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import ch.chhex.blickwinkel.source.SourceCatalog;
import ch.chhex.blickwinkel.story.LeanDistribution;
import ch.chhex.blickwinkel.story.StoryQueryService.StoryArticle;

/**
 * Artikel einer Quelle im Story-Detail: der neueste steht sichtbar, die älteren (z.B. stündliche
 * Updates von Infobae) eingeklappt darunter. Die Gruppen stehen nach ihrem neuesten Artikel,
 * das Aktuellste zuerst. Wer zuerst berichtet hat, zeigt die Markierung «zuerst».
 */
public record ArticleGroup(StoryArticle first, List<StoryArticle> more) {

    public ArticleGroup {
        more = List.copyOf(more);
    }

    /**
     * Gruppiert nach Quelle, neueste Gruppe zuerst, in jeder Gruppe neuester Artikel zuerst.
     * Erwartet die Artikel in zeitlicher Reihenfolge, älteste zuerst (so liefert sie die Abfrage).
     */
    public static List<ArticleGroup> of(List<StoryArticle> chronological) {
        Map<String, List<StoryArticle>> bySource = new LinkedHashMap<>();
        // rückwärts: der erste Treffer pro Quelle ist ihr neuester Artikel
        for (int i = chronological.size() - 1; i >= 0; i--) {
            StoryArticle a = chronological.get(i);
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
