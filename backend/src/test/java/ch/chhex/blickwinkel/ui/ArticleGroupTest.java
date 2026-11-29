package ch.chhex.blickwinkel.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.OffsetDateTime;
import java.util.List;

import org.junit.jupiter.api.Test;

import ch.chhex.blickwinkel.story.StoryQueryService.StoryArticle;

class ArticleGroupTest {

    private static final OffsetDateTime T = OffsetDateTime.parse("2026-11-29T10:00:00Z");

    private static StoryArticle art(long id, String code, String copyOf) {
        return new StoryArticle(id, code, code, "NEWS", "CH", "de", "t" + id, null, "u" + id,
                T.plusMinutes(id), null, copyOf);
    }

    @Test
    void gruppenInDerReihenfolgeIhresErstenArtikels() {
        var groups = ArticleGroup.of(List.of(
                art(1, "infobae", null),
                art(2, "elnuevodiario", "infobae"),
                art(3, "infobae", null),
                art(4, "srf", null),
                art(5, "infobae", null)));

        assertEquals(List.of(1L, 2L, 4L), groups.stream().map(g -> g.first().id()).toList());
        assertEquals(List.of(3L, 5L), groups.get(0).more().stream().map(StoryArticle::id).toList());
        assertEquals(0, groups.get(1).more().size());
    }

    @Test
    void stimmenZaehlenQuellenMitEigenemArtikel() {
        assertEquals(2, ArticleGroup.voices(List.of(
                art(1, "tagesanzeiger", null),
                art(2, "baz", "Tages-Anzeiger"),
                art(3, "srf", null))));
        // BaZ mit einem eigenen Artikel neben der Übernahme ist wieder eine Stimme
        assertEquals(3, ArticleGroup.voices(List.of(
                art(1, "tagesanzeiger", null),
                art(2, "baz", "Tages-Anzeiger"),
                art(3, "baz", null),
                art(4, "srf", null))));
    }
}
