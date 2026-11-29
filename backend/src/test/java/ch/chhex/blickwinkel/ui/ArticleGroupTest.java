package ch.chhex.blickwinkel.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.OffsetDateTime;
import java.util.List;

import org.junit.jupiter.api.Test;

import ch.chhex.blickwinkel.source.Lean;
import ch.chhex.blickwinkel.source.LeanSource;
import ch.chhex.blickwinkel.source.Ownership;
import ch.chhex.blickwinkel.source.SourceCatalog;
import ch.chhex.blickwinkel.source.SourceInfo;
import ch.chhex.blickwinkel.story.LeanDistribution;
import ch.chhex.blickwinkel.story.LanguageScore;
import ch.chhex.blickwinkel.story.StoryQueryService.StoryArticle;

class ArticleGroupTest {

    private static final OffsetDateTime T = OffsetDateTime.parse("2026-11-29T10:00:00Z");

    private static StoryArticle art(long id, String code, String copyOf) {
        return new StoryArticle(id, code, code, "NEWS", "CH", "de", "t" + id, null, "u" + id,
                T.plusMinutes(id), null, copyOf, LanguageScore.NONE);
    }

    @Test
    void neuesteGruppeZuerstUndNeuesterArtikelSichtbar() {
        var groups = ArticleGroup.of(List.of(
                art(1, "infobae", null),
                art(2, "elnuevodiario", "infobae"),
                art(3, "infobae", null),
                art(4, "srf", null),
                art(5, "infobae", null)));

        // Gruppen nach ihrem neuesten Artikel: Infobae (5), SRF (4), El Nuevo Diario (2)
        assertEquals(List.of(5L, 4L, 2L), groups.stream().map(g -> g.first().id()).toList());
        // ältere Infobae-Artikel eingeklappt, neuere zuerst
        assertEquals(List.of(3L, 1L), groups.get(0).more().stream().map(StoryArticle::id).toList());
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

    @Test
    void verteilungNurAusStimmen() {
        var catalog = new SourceCatalog.Snapshot(java.util.Map.of(
                "tagesanzeiger", info("tagesanzeiger", Lean.MITTE_LINKS),
                "baz", info("baz", Lean.MITTE_RECHTS),
                "srf", info("srf", Lean.MITTE_LINKS)));
        // BaZ bringt nur die Übernahme: zählt nicht, also 2 mitte-links, 0 mitte-rechts
        var d = ArticleGroup.distribution(List.of(
                art(1, "tagesanzeiger", null),
                art(2, "baz", "Tages-Anzeiger"),
                art(3, "srf", null),
                art(4, "unbekannt", null)), catalog);
        assertEquals(new LeanDistribution(0, 2, 0, 0, 0, 0, 1), d);
    }

    private static SourceInfo info(String code, Lean lean) {
        return new SourceInfo(code, code, "CH", "de", "NEWS", Ownership.PRIVAT, lean, LeanSource.EIGENE, null, null);
    }
}
