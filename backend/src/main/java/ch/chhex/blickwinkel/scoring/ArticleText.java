package ch.chhex.blickwinkel.scoring;

/** Was ein Gutachter von einem Artikel sieht: immer das Original, nie eine Übersetzung. */
public record ArticleText(long id, String title, String teaser, String language) {
}
