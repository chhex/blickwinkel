package ch.chhex.blickwinkel.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

import org.junit.jupiter.api.Test;

class StoryListParamsTest {

    private static final OffsetDateTime NOW = OffsetDateTime.parse("2026-11-04T10:00:00Z");

    @Test
    void festerZeitraum() {
        var p = StoryListParams.of(48, null, null, 2, null, null);
        assertFalse(p.isRange());
        var f = p.toFilter(NOW);
        assertEquals(NOW.minusHours(48), f.from());
        assertEquals(NOW, f.to());
    }

    @Test
    void datumGewinntUeberFestenZeitraum() {
        var p = StoryListParams.of(48, LocalDate.of(2026, 11, 1), null, 2, null, null);
        assertTrue(p.isRange());
        assertEquals(0, p.hours());
        var f = p.toFilter(NOW);
        assertEquals(Instant.parse("2026-10-31T23:00:00Z"), f.from().toInstant());
        assertEquals(NOW, f.to(), "ohne «bis» gilt bis jetzt");
    }

    @Test
    void bisEinschliesslichAuchImSommer() {
        // 1. Juli: Sommerzeit, UTC+2
        var f = StoryListParams.of(0, null, LocalDate.of(2026, 7, 1), 2, null, null).toFilter(NOW);
        assertEquals(Instant.parse("2026-07-01T22:00:00Z"), f.to().toInstant());
    }

    @Test
    void vertauschteDatenWerdenGetauscht() {
        var p = StoryListParams.of(0, LocalDate.of(2026, 11, 3), LocalDate.of(2026, 11, 1), 2, null, null);
        assertEquals(LocalDate.of(2026, 11, 1), p.von());
        assertEquals(LocalDate.of(2026, 11, 3), p.bis());
    }

    @Test
    void standardsortierungTrendAusserImDatumsbereich() {
        assertEquals(ch.chhex.blickwinkel.story.StorySort.TREND, StoryListParams.of(6, null, null, 3, null, null).sort());
        assertEquals(ch.chhex.blickwinkel.story.StorySort.NEU,
                StoryListParams.of(0, LocalDate.of(2026, 11, 1), null, 3, null, null).sort());
        // ausdrücklich gewählt bleibt gewählt
        assertEquals(ch.chhex.blickwinkel.story.StorySort.NEU, StoryListParams.of(6, null, null, 3, null, "neu").sort());
    }

    @Test
    void trendNurOhneDatumsbereich() {
        assertEquals(ch.chhex.blickwinkel.story.StorySort.TREND, StoryListParams.of(6, null, null, 3, null, "trend").sort());
        assertEquals(ch.chhex.blickwinkel.story.StorySort.NEU,
                StoryListParams.of(0, LocalDate.of(2026, 11, 1), null, 3, null, "trend").sort());
    }

    @Test
    void ungueltigeWerteFallenAufStandard() {
        var p = StoryListParams.of(0, null, null, 0, "  ", null);
        assertEquals(StoryListParams.DEFAULT_HOURS, p.hours());
        assertEquals(1, p.minVoices());
        assertEquals(null, p.q());
    }

    @Test
    void laschenUndRegion() {
        var trend = StoryListParams.of(6, null, null, 3, null, null);
        assertEquals(StoryTab.TREND, trend.tab());
        assertTrue(trend.toFilter(NOW).trendOnly());
        assertTrue(trend.toFilter(NOW).rubrics().isEmpty());

        var politik = StoryListParams.of(6, null, null, 3, null, null, "Politik", "CH");
        assertEquals(ch.chhex.blickwinkel.category.Rubric.POLITIK, politik.tab().rubric());
        assertEquals(java.util.Set.of(ch.chhex.blickwinkel.category.Rubric.POLITIK), politik.toFilter(NOW).rubrics());
        assertEquals(ch.chhex.blickwinkel.source.Region.SCHWEIZ, politik.toFilter(NOW).region());
        assertTrue(!politik.toFilter(NOW).trendOnly());

        assertEquals(StoryTab.ALLE, StoryListParams.of(6, null, null, 3, null, null, "alle", null).tab());
        assertEquals(StoryTab.TREND, StoryListParams.of(6, null, null, 3, null, null, "wetter", "mars").tab());
        assertEquals(null, StoryListParams.of(6, null, null, 3, null, null, "wetter", "mars").region());
        // im Datumsbereich kein Trend: «Im Trend» wird «Alle»
        var range = StoryListParams.of(6, NOW.toLocalDate(), null, 3, null, null, "trend", null);
        assertEquals(StoryTab.ALLE, range.tab());
        assertTrue(!range.toFilter(NOW).trendOnly());
    }

    @Test
    void laschenReihenfolge() {
        assertEquals(java.util.List.of("trend", "alle"),
                StoryTab.all(false).stream().map(StoryTab::code).toList());
        assertEquals(java.util.List.of("trend", "politik", "wirtschaft", "gesellschaft", "wissenschaft", "unglueck",
                "sport", "kultur", "vermischtes", "alle"),
                StoryTab.all(true).stream().map(StoryTab::code).toList());
    }

    @Test
    void regionAusLand() {
        assertEquals(ch.chhex.blickwinkel.source.Region.LATEINAMERIKA,
                ch.chhex.blickwinkel.source.Region.of("do").orElseThrow());
        assertEquals(ch.chhex.blickwinkel.source.Region.ASIEN,
                ch.chhex.blickwinkel.source.Region.of("HK").orElseThrow());
        assertTrue(ch.chhex.blickwinkel.source.Region.of("ZZ").isEmpty());
    }
}
