package ch.chhex.blickwinkel.ui;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.matchesRegex;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.mockito.ArgumentCaptor;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import ch.chhex.blickwinkel.source.Lean;
import ch.chhex.blickwinkel.source.LeanSource;
import ch.chhex.blickwinkel.source.Ownership;
import ch.chhex.blickwinkel.source.SourceCatalog;
import ch.chhex.blickwinkel.source.SourceInfo;
import ch.chhex.blickwinkel.source.SourceStatusService;
import ch.chhex.blickwinkel.source.SourceStatusService.FeedStatus;
import ch.chhex.blickwinkel.source.SourceStatusService.LanguageStats;
import ch.chhex.blickwinkel.source.SourceStatusService.OwnShare;
import ch.chhex.blickwinkel.source.SourceStatusService.SourceOption;
import ch.chhex.blickwinkel.story.LanguageScore;
import ch.chhex.blickwinkel.story.LeanDistribution;
import ch.chhex.blickwinkel.story.StoryFilter;
import ch.chhex.blickwinkel.translation.TitleTranslationService;
import ch.chhex.blickwinkel.translation.TitleTranslationService.TitleRef;
import ch.chhex.blickwinkel.translation.TitleTranslationService.TitleTranslations;
import ch.chhex.blickwinkel.story.StoryQueryService;
import ch.chhex.blickwinkel.story.StorySort;
import ch.chhex.blickwinkel.story.StoryQueryService.Singleton;
import ch.chhex.blickwinkel.story.StoryQueryService.StoryArticle;
import ch.chhex.blickwinkel.story.StoryQueryService.StoryDetail;
import ch.chhex.blickwinkel.story.StoryQueryService.StorySummary;
import ch.chhex.blickwinkel.translation.TranslationClient.Usage;
import ch.chhex.blickwinkel.translation.TranslationException;
import ch.chhex.blickwinkel.translation.TranslationService;
import ch.chhex.blickwinkel.translation.TranslationService.ArticleText;
import ch.chhex.blickwinkel.translation.TranslationService.Translation;

/**
 * Rendert alle Seiten mit Beispieldaten. Fängt Fehler in Templates und
 * Ausdrücken ab, die sonst erst im Browser auffallen würden.
 */
@WebMvcTest(UiController.class)
@Import(Formats.class)
class UiControllerTest {

    private static final OffsetDateTime T = OffsetDateTime.of(2026, 11, 1, 15, 33, 0, 0, ZoneOffset.UTC);

    /** 300 Zeichen Anfang plus ein erkennbares Ende, damit der aufklappbare Teil greift. */
    private static final String LANGER_TEASER = "x".repeat(300) + "ENDE-DES-TEASERS";

    @Autowired
    MockMvc mvc;

    @MockitoBean
    StoryQueryService stories;

    @MockitoBean
    SourceStatusService status;

    @MockitoBean
    TranslationService translations;

    @MockitoBean
    SourceCatalog catalog;

    @MockitoBean
    TitleTranslationService titleTranslations;

    private static final ArticleText LE_TEMPS = new ArticleText(3, "https://letemps.ch/c",
            "Le budget militaire augmente", "Le Conseil fédéral a décidé.", "fr");

    @BeforeEach
    void beispieldaten() {
        when(stories.search(any())).thenReturn(List.of(
                new StorySummary(505, "Bundesrat erhöht Armeebudget", 2, "de", T, T.plusHours(7), 4, 3, 2,
                        // watson fehlt bewusst im Katalog: Platzhalter mit Code; bringt nur Übernommenes
                        List.of("nzz", "srf", "watson"), List.of("watson"),
                        // 2 mitte-links, 1 links, 1 mitte-rechts: 3 von 4 links der Mitte -> Tendenz links
                        new LeanDistribution(1, 2, 0, 1, 0, 1, 0),
                        // 3 Redaktionen neu in den letzten 3 Stunden -> Trend
                        3)));

        when(titleTranslations.translate(any(), any())).thenReturn(TitleTranslations.NONE);
        when(titleTranslations.translate(any(), eq("en"))).thenReturn(new TitleTranslations("en",
                Map.of(2L, "Federal Council raises army budget"), null));
        when(titleTranslations.translate(any(), eq("es"))).thenReturn(new TitleTranslations("es",
                Map.of(), "Das DeepL-Kontingent für diesen Monat ist aufgebraucht."));

        when(catalog.snapshot()).thenReturn(new SourceCatalog.Snapshot(Map.of(
                "nzz", new SourceInfo("nzz", "NZZ", "CH", "de", "NEWS", Ownership.PRIVAT, Lean.MITTE_RECHTS,
                        LeanSource.EIGENE, null, "NZZ-Gruppe"),
                "srf", new SourceInfo("srf", "SRF News", "CH", "de", "NEWS", Ownership.OEFFENTLICH,
                        Lean.MITTE_LINKS, LeanSource.EIGENE, "Gebühren (Serafe)", "SRG SSR"),
                "guardian", new SourceInfo("guardian", "The Guardian", "GB", "en", "NEWS", Ownership.PRIVAT,
                        Lean.MITTE_LINKS, LeanSource.ALLSIDES, null, null),
                "sputnik", new SourceInfo("sputnik", "Sputnik Mundo", "RU", "es", "NEWS", Ownership.STAATLICH,
                        Lean.KEINE, LeanSource.EIGENE, "russischer Staat", "Rossiya Segodnya"))));

        when(stories.story(anyLong())).thenReturn(Optional.empty());
        when(stories.story(505)).thenReturn(Optional.of(new StoryDetail(505, "Bundesrat erhöht Armeebudget",
                T, T.plusHours(7), List.of(
                        // in Erscheinungsreihenfolge, wie sie die Abfrage liefert
                        new StoryArticle(1, "nzz-meinung", "NZZ Meinung", "OPINION", "CH", "de",
                                "Die Armee braucht mehr", "Ein Kommentar", "https://nzz.ch/a", T, 0.81f, null, LanguageScore.NONE),
                        new StoryArticle(2, "srf", "SRF News", "NEWS", "CH", "de", "Mehr Geld für die Armee",
                                null, "https://srf.ch/b", T.plusHours(1), null, null, LanguageScore.NONE),
                        new StoryArticle(3, "letemps", "Le Temps", "NEWS", "CH", "fr",
                                "Le budget de l'armée augmente", LANGER_TEASER, "https://letemps.ch/c",
                                T.plusHours(2), 0.74f, null, LanguageScore.NONE),
                        new StoryArticle(4, "guardian", "The Guardian", "NEWS", "GB", "en",
                                "Swiss raise defence spending", null, "https://theguardian.com/d",
                                T.plusHours(3), 0.72f, null, new LanguageScore(true, "CLICKBAIT", "WERTEND", 0, 1,
                                        List.of("Clickbait: «shocking»", "Clickbait: Ausrufezeichen",
                                                "wertend: «outrageous»", "Meinung: «must»",
                                                "Wortwahl rechts codiert: «illegal alien…»")))))));

        // Gruppierung und Übernahmen: Infobae schreibt viel, El Nuevo Diario übernimmt (EFE)
        when(stories.story(606)).thenReturn(Optional.of(new StoryDetail(606, "Haití reabrirá el hospital",
                T, T.plusHours(5), List.of(
                        new StoryArticle(61, "infobae", "Infobae", "NEWS", "AR", "es",
                                "Haití reabrirá el principal hospital", null, "https://infobae.com/1", T, 1f, null, LanguageScore.NONE),
                        new StoryArticle(62, "elnuevodiario", "El Nuevo Diario", "NEWS", "DO", "es",
                                "Haití reabrirá el principal hospital", null, "https://end.do/2",
                                T.plusHours(1), 0.95f, "Infobae", LanguageScore.NONE),
                        new StoryArticle(63, "infobae", "Infobae", "NEWS", "AR", "es",
                                "Actualización: hospital de Puerto Príncipe", null, "https://infobae.com/3",
                                T.plusHours(2), 0.9f, null, LanguageScore.NONE),
                        new StoryArticle(64, "srf", "SRF News", "NEWS", "CH", "de",
                                "Haiti öffnet Spital wieder", null, "https://srf.ch/4", T.plusHours(3), 0.8f, null, LanguageScore.NONE),
                        new StoryArticle(65, "infobae", "Infobae", "NEWS", "AR", "es",
                                "Otra actualización", null, "https://infobae.com/5", T.plusHours(4), 0.88f, null, LanguageScore.NONE)))));

        when(stories.singletons(anyInt(), any(), anyInt())).thenReturn(List.of(
                new Singleton(1, "NZZ", "Knapp verpasst", "https://nzz.ch/c", T, 505L, "Bundesrat erhöht Armeebudget", 0.68),
                new Singleton(2, "SRF News", "Ganz allein", "https://srf.ch/d", T, null, null, null)));

        Map<String, Long> pipeline = new LinkedHashMap<>();
        pipeline.put("NEW", 3L);
        pipeline.put("EMBEDDED", 0L);
        pipeline.put("CLUSTERED", 560L);
        pipeline.put("FAILED", 0L);
        when(status.pipeline()).thenReturn(pipeline);
        when(status.feeds()).thenReturn(List.of(
                new FeedStatus("nzz", "NZZ", "CH", "NEWS", "https://www.nzz.ch/recent.rss", T, null, 120, 16),
                new FeedStatus("ft", "Financial Times", "GB", "NEWS", "https://www.ft.com/rss/home", null, "HTTP 403", 0, 0)));
        when(status.activeSources()).thenReturn(List.of(new SourceOption("nzz", "NZZ")));
        when(status.languageStats(anyInt())).thenReturn(List.of(
                new LanguageStats("watson", "watson", "NEWS", 200, 24, 50, 10, 3, 1),
                new LanguageStats("lemonde", "Le Monde", "NEWS", 0, 0, 0, 0, 0, 0)));
        when(status.ownShare(anyInt())).thenReturn(List.of(
                new OwnShare("baz", "Basler Zeitung", 507, 110),
                new OwnShare("nzz", "NZZ", 0, 0)));

        when(translations.isEnabled()).thenReturn(true);
        when(translations.targetLanguages()).thenReturn(List.of("de", "en", "es"));
        when(translations.article(anyLong())).thenReturn(Optional.empty());
        when(translations.article(3)).thenReturn(Optional.of(LE_TEMPS));
        when(translations.translate(eq(LE_TEMPS), eq("de"))).thenReturn(new Translation("de",
                "Das Armeebudget steigt", "Der Bundesrat hat entschieden.", "fr", "deepl"));
        when(translations.translate(eq(LE_TEMPS), eq("es")))
                .thenThrow(new TranslationException("Das DeepL-Kontingent für diesen Monat ist aufgebraucht."));
        when(translations.usage()).thenReturn(Optional.of(new Usage(12345, 500000)));
    }

    @Test
    void startseiteLeitetWeiter() throws Exception {
        mvc.perform(get("/")).andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/stories"));
    }

    @Test
    void storiesGanzeSeite() throws Exception {
        mvc.perform(get("/stories"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("<html")))
                .andExpect(content().string(containsString("Bundesrat erhöht Armeebudget")))
                .andExpect(content().string(containsString(" · 3 Quellen · 4 Artikel · 01.11. 16:33 – 23:33")))
                // mit Cache-Busting steht ein Hash vor .js, deshalb nur der Anfang
                .andExpect(content().string(containsString("/vendor/htmx-2.0.11.min")));
    }

    private StoryFilter captureFilter() {
        var captor = ArgumentCaptor.forClass(StoryFilter.class);
        // mehrere Aufrufe im selben Test: der letzte zählt
        verify(stories, org.mockito.Mockito.atLeastOnce()).search(captor.capture());
        return captor.getValue();
    }

    @Test
    void storiesFilterKommenImServiceAn() throws Exception {
        mvc.perform(get("/stories").param("q", "  Armee  Budget ").param("sort", "stimmen")
                        .param("minStimmen", "3").param("hours", "48").header("HX-Request", "true"))
                .andExpect(status().isOk());
        var f = captureFilter();
        assertEquals("Armee Budget", f.query());
        assertEquals(StorySort.STIMMEN, f.sort());
        assertEquals(3, f.minVoices());
        long stunden = java.time.Duration.between(f.from(), f.to()).toHours();
        assertEquals(48, stunden);
    }

    @Test
    void datumsbereichInSchweizerZeit() throws Exception {
        mvc.perform(get("/stories").param("von", "2026-11-01").param("bis", "2026-11-02"))
                .andExpect(status().isOk())
                // im Formular steht jetzt «Datumsbereich» statt eines festen Zeitraums
                .andExpect(content().string(containsString("<option value=\"0\" selected=\"selected\">Datumsbereich</option>")))
                .andExpect(content().string(containsString("value=\"2026-11-01\"")));
        var f = captureFilter();
        // 1.11. 00:00 Zürich (Winterzeit, UTC+1) bis 3.11. 00:00 Zürich, also «bis» einschliesslich
        assertEquals(java.time.Instant.parse("2026-10-31T23:00:00Z"), f.from().toInstant());
        assertEquals(java.time.Instant.parse("2026-11-02T23:00:00Z"), f.to().toInstant());
    }

    @Test
    void ohneSucheUndMitUnbekannterSortierung() throws Exception {
        mvc.perform(get("/stories").param("q", "   ").param("sort", "quatsch")).andExpect(status().isOk());
        var f = captureFilter();
        assertNull(f.query());
        assertEquals(StorySort.NEU, f.sort());
        // Standard: letzte 6 Stunden, mindestens 3 Stimmen
        assertEquals(6, java.time.Duration.between(f.from(), f.to()).toHours());
        assertEquals(3, f.minVoices());
    }

    @Test
    void leeresSuchergebnisNenntDenBegriff() throws Exception {
        when(stories.search(any())).thenReturn(List.of());
        mvc.perform(get("/stories").param("rubrik", "alle").param("q", "Fondue").header("HX-Request", "true"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Keine Stories mit «Fondue» in diesem Zeitraum.")));
        // in «Im Trend»: dieselbe Suche in allen Stories anbieten, nicht «wenig Bewegung»
        mvc.perform(get("/stories").param("q", "Fondue").header("HX-Request", "true"))
                .andExpect(content().string(containsString("Keine Stories mit «Fondue» im Trend.")))
                .andExpect(content().string(containsString("href=\"/stories?rubrik=alle&amp;q=Fondue\"")))
                .andExpect(content().string(not(containsString("Gerade wenig Bewegung"))));
    }

    @Test
    void anzahlTreffer() throws Exception {
        mvc.perform(get("/stories").header("HX-Request", "true"))
                .andExpect(content().string(containsString("1 Story")));
    }

    @Test
    void sortierungImFormular() throws Exception {
        mvc.perform(get("/stories").param("sort", "artikel"))
                .andExpect(content().string(containsString("<option value=\"artikel\" selected=\"selected\">Meiste Artikel</option>")));
    }

    @Test
    void storiesNurFragmentFuerHtmx() throws Exception {
        mvc.perform(get("/stories").param("hours", "48").header("HX-Request", "true"))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("<html"))))
                .andExpect(content().string(containsString("id=\"list\"")))
                .andExpect(content().string(containsString("Bundesrat erhöht Armeebudget")));
    }

    @Test
    void storyDetail() throws Exception {
        mvc.perform(get("/stories/505"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Die Armee braucht mehr")))
                .andExpect(content().string(containsString("Meinung")))
                .andExpect(content().string(containsString("0.81")));
    }

    @Test
    void langerTeaserIstAufklappbarUndVollstaendig() throws Exception {
        mvc.perform(get("/stories/505"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("<details class=\"teaser\">")))
                .andExpect(content().string(containsString("… mehr")))
                .andExpect(content().string(containsString("ENDE-DES-TEASERS")))
                // kurzer Teaser bleibt ohne Aufklappen
                .andExpect(content().string(containsString(">Ein Kommentar<")));
    }

    @Test
    void storyDetailZeigtFilterUndMarkiertErstenArtikel() throws Exception {
        String html = mvc.perform(get("/stories/505"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("name=\"quelle\" value=\"guardian\"")))
                .andExpect(content().string(containsString("name=\"sprache\" value=\"fr\"")))
                .andExpect(content().string(containsString("name=\"land\" value=\"GB\"")))
                .andExpect(content().string(containsString(">zuerst<")))
                .andExpect(content().string(containsString("class=\"badge land\"")))
                // Zeit und Quelle in einer Zeile über der Schlagzeile; Ähnlichkeit nur im Tooltip
                .andExpect(content().string(containsString(">01.11.</small>")))
                .andExpect(content().string(containsString("title=\"Ähnlichkeit zum Mittelpunkt der Story: ")))
                .andExpect(content().string(not(containsString(">Ähnl.<"))))
                .andExpect(content().string(containsString(">16:33<")))
                // SRF: Finanzierung als eigene Zeile
                .andExpect(content().string(containsString(">öffentlich finanziert<")))
                // ohne Filter keine Zeile «x von y»
                .andExpect(content().string(not(containsString("von 4 Artikeln"))))
                .andReturn().getResponse().getContentAsString();
        // Neueste zuerst: Guardian (zuletzt) vor NZZ Meinung (zuerst)
        int nzz = html.indexOf("Die Armee braucht mehr");
        int guardian = html.indexOf("Swiss raise defence spending");
        assertEquals(true, guardian > 0 && nzz > guardian, "Guardian vor NZZ");
    }

    @Test
    void storyDetailFiltertNachQuelle() throws Exception {
        mvc.perform(get("/stories/505").param("quelle", "srf").param("quelle", "guardian"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Mehr Geld für die Armee")))
                .andExpect(content().string(containsString("Swiss raise defence spending")))
                .andExpect(content().string(not(containsString("Le budget de l&#39;armée augmente"))))
                .andExpect(content().string(containsString("2 von 4 Artikeln")))
                // Auswahl bleibt angekreuzt, «zuerst» bleibt beim ältesten Artikel der ganzen Story
                .andExpect(content().string(containsString("value=\"srf\" checked")))
                .andExpect(content().string(not(containsString(">zuerst<"))));
    }

    @Test
    void storyDetailFilterKombiniertSpracheUndLand() throws Exception {
        mvc.perform(get("/stories/505").param("sprache", "DE").param("land", "ch"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("2 von 4 Artikeln")))
                .andExpect(content().string(not(containsString("Swiss raise defence spending"))));
    }

    @Test
    void storyDetailFilterOhneTreffer() throws Exception {
        mvc.perform(get("/stories/505").param("quelle", "gibtsnicht"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Keine Artikel für diese Auswahl.")))
                .andExpect(content().string(containsString("alle anzeigen")));
    }

    @Test
    void storyDetailNurTabelleFuerHtmx() throws Exception {
        mvc.perform(get("/stories/505").param("land", "GB").header("HX-Request", "true"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("id=\"articles\"")))
                .andExpect(content().string(containsString("Swiss raise defence spending")))
                .andExpect(content().string(not(containsString("<html"))))
                .andExpect(content().string(not(containsString("<legend>Quelle</legend>"))));
    }

    @Test
    void uebersichtZeigtEinordnungDerQuellen() throws Exception {
        mvc.perform(get("/stories"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(">SRF News<")))
                // öffentlich: Zeichen; privat: keins
                .andExpect(content().string(containsString("aria-label=\"öffentlich finanziert\"")))
                .andExpect(content().string(containsString("aria-label=\"Ausrichtung mitte-links\"")))
                .andExpect(content().string(containsString(
                        "title=\"SRF News · CH · öffentlich finanziert, SRG SSR · Ausrichtung: mitte-links (eigene Einschätzung) · Gebühren (Serafe)\"")))
                .andExpect(content().string(containsString("class=\"on\"")))
                // Übersicht: nur Punkte, kein Kürzel (steht im Tooltip)
                .andExpect(content().string(not(containsString("class=\"lean-text\">M-L<"))))
                // nicht im Katalog: Code als Name, ohne Skala
                .andExpect(content().string(containsString(">watson<")))
                .andExpect(content().string(containsString("watson · privat · Ausrichtung: nicht eingeordnet")));
    }

    @Test
    void storyDetailZeigtEinordnung() throws Exception {
        mvc.perform(get("/stories/505"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(
                        "The Guardian · GB · privat · Ausrichtung: mitte-links (AllSides)")))
                // Skala mit Enden, ohne ausgeschriebenes Wort (das steht im Tooltip)
                .andExpect(content().string(containsString("class=\"lean-end\">L<")))
                .andExpect(content().string(not(containsString(">mitte-links<"))))
                // Finanzierung als eigene Zeile, nur wenn nicht privat
                .andExpect(content().string(not(containsString(">privat<"))));
    }

    @Test
    void statusZeigtEinordnungJeFeed() throws Exception {
        mvc.perform(get("/status"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("NZZ · CH · privat, NZZ-Gruppe · Ausrichtung: mitte-rechts")))
                // Status: nur Kürzel, keine Punkte
                .andExpect(content().string(containsString("class=\"lean-text\">M-R<")))
                .andExpect(content().string(not(containsString("lean-scale"))));
    }

    @Test
    void titelUebersetztMitOriginalImTooltip() throws Exception {
        mvc.perform(get("/stories").param("titel", "en"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(">Federal Council raises army budget<")))
                .andExpect(content().string(containsString("title=\"Original: Bundesrat erhöht Armeebudget\"")))
                // Leerraum zwischen den Attributen egal: Thymeleaf übernimmt Zeilenumbrüche aus dem Template
                .andExpect(content().string(matchesRegex(
                        "(?s).*<option value=\"en\"\\s+selected=\"selected\">EN</option>.*")));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<TitleRef>> refs = ArgumentCaptor.forClass(List.class);
        verify(titleTranslations).translate(refs.capture(), eq("en"));
        assertEquals(List.of(new TitleRef(2, "Bundesrat erhöht Armeebudget", "de")), refs.getValue());
    }

    @Test
    void titelOhneWahlImOriginal() throws Exception {
        mvc.perform(get("/stories"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(">Bundesrat erhöht Armeebudget<")))
                .andExpect(content().string(not(containsString("Original: "))))
                .andExpect(content().string(containsString("<option value=\"\" selected=\"selected\">Original</option>")));
    }

    @Test
    void titelFehlerZeigtOriginalUndMeldung() throws Exception {
        mvc.perform(get("/stories").param("titel", "es").header("HX-Request", "true"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Nicht alle Titel übersetzt: Das DeepL-Kontingent")))
                .andExpect(content().string(containsString(">Bundesrat erhöht Armeebudget<")));
    }

    @Test
    void uebersichtZeigtStimmenUndBlasseKopierer() throws Exception {
        mvc.perform(get("/stories"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(">2 Stimmen</strong>")))
                .andExpect(content().string(containsString("class=\"source-chip copy-only\"")))
                .andExpect(content().string(matchesRegex(
                        "(?s).*<option value=\"3\"\\s+selected=\"selected\">3 Stimmen</option>.*")));
    }

    @Test
    void detailGruppiertProQuelleUndMarkiertUebernahmen() throws Exception {
        String html = mvc.perform(get("/stories/606"))
                .andExpect(status().isOk())
                // Infobae: erste Zeile sichtbar, zwei weitere eingeklappt
                .andExpect(content().string(containsString("+ 2 weitere Artikel von Infobae")))
                .andExpect(content().string(containsString("class=\"more\"")))
                .andExpect(content().string(containsString(">gleicher Titel wie Infobae<")))
                // 3 Quellen, aber nur 2 Stimmen: El Nuevo Diario bringt nur die Übernahme
                .andExpect(content().string(containsString(">2 Stimmen</strong>")))
                .andExpect(content().string(containsString(" · 3 Quellen · 5 Artikel · ")))
                .andReturn().getResponse().getContentAsString();
        // Gruppen nach ihrem neuesten Artikel: Infobae (Update 5), SRF, El Nuevo Diario;
        // in der Infobae-Gruppe sichtbar das neueste Update, die älteren eingeklappt darunter
        int infobaeNeu = html.indexOf("https://infobae.com/5");
        int infobaeAlt = html.indexOf("https://infobae.com/1");
        int srf = html.indexOf("https://srf.ch/4");
        int nuevoDiario = html.indexOf("https://end.do/2");
        assertEquals(true, infobaeNeu < infobaeAlt && infobaeAlt < srf && srf < nuevoDiario,
                "Gruppen: " + infobaeNeu + " " + infobaeAlt + " " + srf + " " + nuevoDiario);
    }

    @Test
    void statusZeigtEigenleistung() throws Exception {
        mvc.perform(get("/status"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(">22 %<")))
                .andExpect(content().string(containsString("110 von 507")))
                // ohne Artikel keine Division durch null
                .andExpect(content().string(containsString(">0 %<")));
    }

    @Test
    void uebersichtZeigtVerteilungUndTendenz() throws Exception {
        mvc.perform(get("/stories"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(">Tendenz links<")))
                .andExpect(content().string(containsString("class=\"lean-dist\"")))
                // Abschnitte links -> rechts, Breite in Prozent der Stimmen mit Richtung
                .andExpect(content().string(containsString("style=\"width: 25.0%\"")))
                .andExpect(content().string(containsString("style=\"width: 50.0%\"")))
                .andExpect(content().string(containsString(
                        "title=\"Stimmen: 1 links, 2 mitte-links, 1 mitte-rechts · 1 ohne Richtung\"")));
    }

    @Test
    void detailZeigtVerteilungMitBeschriftung() throws Exception {
        // Story 606: SRF (mitte-links) ist die einzige Stimme mit Richtung, Infobae ist nicht eingeordnet
        mvc.perform(get("/stories/606"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("class=\"lean-dist large\"")))
                .andExpect(content().string(containsString(">M-L 1<")))
                .andExpect(content().string(containsString("Stimmen: 1 mitte-links · 1 nicht eingeordnet")))
                .andExpect(content().string(not(containsString(">Tendenz "))));
    }

    @Test
    void klickAufBalkenFiltertNachRichtung() throws Exception {
        // Story 505: SRF und Guardian sind mitte-links; NZZ Meinung und Le Temps nicht eingeordnet
        mvc.perform(get("/stories/505").param("richtung", "mitte-links").header("HX-Request", "true"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("2 von 4 Artikeln")))
                .andExpect(content().string(containsString("Mehr Geld für die Armee")))
                .andExpect(content().string(not(containsString("Die Armee braucht mehr"))))
                // Balken im Fragment, gewählter Abschnitt markiert
                .andExpect(content().string(containsString("lean-bar has-selection")))
                .andExpect(content().string(containsString("seg d1 selected")))
                .andExpect(content().string(containsString("data-code=\"mitte-links\"")));
    }

    @Test
    void richtungImFormularVersteckt() throws Exception {
        mvc.perform(get("/stories/505"))
                .andExpect(status().isOk())
                .andExpect(content().string(matchesRegex(
                        "(?s).*<input type=\"hidden\" name=\"richtung\" value=\"\"\\s+disabled=\"disabled\">.*")));
        mvc.perform(get("/stories/505").param("richtung", "unsinn"))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("von 4 Artikeln"))));
    }

    @Test
    void detailZeigtSprachanalyseMitBegruendung() throws Exception {
        mvc.perform(get("/stories/505"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(">Clickbait</span>")))
                .andExpect(content().string(containsString("title=\"Clickbait: «shocking» · Clickbait: Ausrufezeichen\"")))
                .andExpect(content().string(containsString(">wertend</span>")))
                .andExpect(content().string(containsString("title=\"wertend: «outrageous» · Meinung: «must»\"")))
                .andExpect(content().string(containsString(">Wortwahl rechts codiert</span>")))
                .andExpect(content().string(not(containsString(">Wortwahl links codiert</span>"))))
                // die übrigen Artikel sind (im Test) nicht bewertet
                .andExpect(content().string(containsString(">nicht bewertet</small>")));
    }

    @Test
    void statusZeigtSprachanalyseProQuelle() throws Exception {
        mvc.perform(get("/status"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(">12 %</td>")))
                .andExpect(content().string(containsString(">25 % / 5 %</td>")))
                .andExpect(content().string(containsString(">3 / 1</td>")))
                .andExpect(content().string(containsString("nicht bewertet (keine Regeln für die Sprache)")));
    }

    @Test
    void trendMarkierungUndSortierung() throws Exception {
        mvc.perform(get("/stories"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(">▲ +3 in 3 h<")))
                .andExpect(content().string(containsString(">Im Trend</option>")));
        mvc.perform(get("/stories").param("sort", "trend")).andExpect(status().isOk());
        assertEquals(StorySort.TREND, captureFilter().sort());
    }

    @Test
    void keinTrendImDatumsbereich() throws Exception {
        mvc.perform(get("/stories").param("von", "2026-11-01").param("sort", "trend"))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("▲ +"))))
                .andExpect(content().string(not(containsString(">Im Trend</option>"))));
        assertEquals(StorySort.NEU, captureFilter().sort());
    }

    @Test
    void unbekannteStory() throws Exception {
        mvc.perform(get("/stories/999")).andExpect(status().isNotFound());
    }

    @Test
    void einzelmeldungenMarkiertKnappeFaelle() throws Exception {
        mvc.perform(get("/einzelmeldungen"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Knapp verpasst")))
                .andExpect(content().string(containsString("class=\"near\"")))
                .andExpect(content().string(containsString("keine im Zeitfenster")));
    }

    @Test
    void einzelmeldungenFilterNachQuelle() throws Exception {
        mvc.perform(get("/einzelmeldungen").param("source", "nzz").header("HX-Request", "true"))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("<html"))));
        org.mockito.Mockito.verify(stories).singletons(anyInt(), eq("nzz"), anyInt());
    }

    @Test
    void storyDetailZeigtUebersetzungsKnoepfeOhneEigeneSprache() throws Exception {
        mvc.perform(get("/stories/505"))
                .andExpect(status().isOk())
                // NZZ-Artikel (de): EN und ES angeboten, DE nicht
                .andExpect(content().string(containsString("hx-get=\"/articles/1/text?lang=en\"")))
                .andExpect(content().string(containsString("hx-get=\"/articles/1/text?lang=es\"")))
                .andExpect(content().string(not(containsString("hx-get=\"/articles/1/text?lang=de\""))))
                // Le-Temps-Artikel (fr): alle drei
                .andExpect(content().string(containsString("hx-get=\"/articles/3/text?lang=de\"")));
    }

    @Test
    void ohneSchluesselKeineKnoepfe() throws Exception {
        when(translations.isEnabled()).thenReturn(false);
        mvc.perform(get("/stories/505"))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("/text?lang="))));
    }

    @Test
    void uebersetzterTextAlsFragment() throws Exception {
        mvc.perform(get("/articles/3/text").param("lang", "de").header("HX-Request", "true"))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("<html"))))
                .andExpect(content().string(containsString("Das Armeebudget steigt")))
                .andExpect(content().string(containsString("Der Bundesrat hat entschieden.")))
                .andExpect(content().string(containsString("übersetzt aus FR · DeepL ·")))
                .andExpect(content().string(containsString(">Original<")))
                // DE ist jetzt aktiv und wird nicht mehr angeboten, EN und ES schon
                .andExpect(content().string(not(containsString("/articles/3/text?lang=de"))))
                .andExpect(content().string(containsString("/articles/3/text?lang=en")));
    }

    @Test
    void originalAlsFragment() throws Exception {
        mvc.perform(get("/articles/3/text").header("HX-Request", "true"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Le budget militaire augmente")))
                .andExpect(content().string(not(containsString("übersetzt"))));
    }

    @Test
    void fehlerErscheintImFragment() throws Exception {
        mvc.perform(get("/articles/3/text").param("lang", "es").header("HX-Request", "true"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Kontingent für diesen Monat ist aufgebraucht")))
                .andExpect(content().string(containsString("Le budget militaire augmente")));
    }

    @Test
    void unbekannterArtikel() throws Exception {
        mvc.perform(get("/articles/99/text").param("lang", "de")).andExpect(status().isNotFound());
    }

    @Test
    void statusZeigtKontingent() throws Exception {
        mvc.perform(get("/status"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("12’345")))
                .andExpect(content().string(containsString("500’000")))
                .andExpect(content().string(containsString("2 %")));
    }

    @Test
    void statusSeite() throws Exception {
        mvc.perform(get("/status"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("560")))
                .andExpect(content().string(containsString("HTTP 403")))
                .andExpect(content().string(containsString("nie")));
    }

    @Test
    void laschenProRubrikWennKategorisiert() throws Exception {
        when(stories.hasCategories()).thenReturn(true);
        when(stories.search(any())).thenReturn(List.of(
                new StorySummary(505, "Bundesrat erhöht Armeebudget", 2, "de", T, T.plusHours(7), 4, 3, 2,
                        List.of("nzz"), List.of(), new LeanDistribution(0, 0, 0, 1, 0, 0, 0), 0,
                        new ch.chhex.blickwinkel.category.StoryCategory(
                                ch.chhex.blickwinkel.category.Rubric.POLITIK, true, "Attentat, Anteilnahme"))));

        mvc.perform(get("/stories").param("rubrik", "politik"))
                .andExpect(status().isOk())
                .andExpect(content().string(matchesRegex("(?s).*value=\"politik\"\\s+checked.*")))
                .andExpect(content().string(containsString(">▲ Im Trend</span>")))
                .andExpect(content().string(containsString("title=\"Wissenschaft/Technik\">")))
                .andExpect(content().string(containsString(">Alle</span>")))
                .andExpect(content().string(containsString("title=\"Attentat, Anteilnahme\">Politik</span>")))
                .andExpect(content().string(containsString(">sensibel</span>")));

        var f = captureFilter();
        assertEquals(java.util.Set.of(ch.chhex.blickwinkel.category.Rubric.POLITIK), f.rubrics());
        assertEquals(false, f.trendOnly());
    }

    @Test
    void startseiteZeigtNurTrendsOhneRubrikLaschenWennNichtKategorisiert() throws Exception {
        mvc.perform(get("/stories"))
                .andExpect(status().isOk())
                .andExpect(content().string(matchesRegex("(?s).*value=\"trend\"\\s+checked.*")))
                .andExpect(content().string(containsString("value=\"alle\"")))
                .andExpect(content().string(not(containsString("value=\"politik\""))))
                .andExpect(content().string(containsString("1 Story im Trend")));
        var f = captureFilter();
        assertEquals(true, f.trendOnly());
        assertTrue(f.rubrics().isEmpty());
    }

    @Test
    void trendLeerSagtEsEhrlich() throws Exception {
        when(stories.search(any())).thenReturn(List.of());
        mvc.perform(get("/stories").header("HX-Request", "true"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Gerade wenig Bewegung")))
                .andExpect(content().string(containsString("href=\"/stories?rubrik=alle\"")));
        mvc.perform(get("/stories").param("rubrik", "alle").header("HX-Request", "true"))
                .andExpect(content().string(not(containsString("Gerade wenig Bewegung"))))
                .andExpect(content().string(containsString("Keine Stories in diesem Zeitraum.")));
        assertEquals(false, captureFilter().trendOnly());
    }

    @Test
    void regionFilter() throws Exception {
        mvc.perform(get("/stories").param("region", "latam"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("<option value=\"latam\" selected=\"selected\">Lateinamerika</option>")));
        assertEquals(ch.chhex.blickwinkel.source.Region.LATEINAMERIKA, captureFilter().region());

        mvc.perform(get("/stories").param("region", "mars").header("HX-Request", "true")).andExpect(status().isOk());
        assertNull(captureFilter().region());
    }

    @Test
    void imDatumsbereichKeineTrendLasche() throws Exception {
        mvc.perform(get("/stories").param("von", "2026-11-01"))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("value=\"trend\""))))
                .andExpect(content().string(matchesRegex("(?s).*value=\"alle\"\\s+checked.*")));
        assertEquals(false, captureFilter().trendOnly());
    }

    @Test
    void spracheBeiSportAusgeblendet() throws Exception {
        when(stories.story(707)).thenReturn(Optional.of(new StoryDetail(707, "Dramatischer Sieg in letzter Sekunde",
                T, T.plusHours(1), List.of(
                        new StoryArticle(71, "nzz", "NZZ", "NEWS", "CH", "de", "Wahnsinn! Was für ein Spiel", null,
                                "https://nzz.ch/s", T, 1f, null, new LanguageScore(true, "CLICKBAIT", "WERTEND", 0, 0,
                                        List.of("Clickbait: Ausrufezeichen")))),
                new ch.chhex.blickwinkel.category.StoryCategory(ch.chhex.blickwinkel.category.Rubric.SPORT, false,
                        "Fussballspiel"),
                false)));

        mvc.perform(get("/stories/707"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Sprachanalyse bei dieser Rubrik ausgeblendet")))
                .andExpect(content().string(containsString(">Sport</span>")))
                .andExpect(content().string(not(containsString("lang-score"))));

        // ohne Kategorie bleibt die Sprachanalyse sichtbar
        mvc.perform(get("/stories/505"))
                .andExpect(content().string(containsString("lang-score")))
                .andExpect(content().string(not(containsString("Sprachanalyse bei"))));
    }

    @Test
    void sucheInDerNavigationUeberAlleStories() throws Exception {
        // von jeder Seite: Lupe mit Suchfeld, sucht in allen Stories der letzten 7 Tage
        mvc.perform(get("/status"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("class=\"nav-search\"")))
                .andExpect(content().string(containsString("<input type=\"hidden\" name=\"rubrik\" value=\"alle\">")))
                .andExpect(content().string(containsString("<input type=\"hidden\" name=\"hours\" value=\"168\">")));
        // aktive Suche: über der Liste, entfernbar; Lupe aufgeklappt mit dem Begriff
        mvc.perform(get("/stories").param("rubrik", "alle").param("q", "Armee"))
                .andExpect(content().string(containsString("Suche: <strong>Armee</strong>")))
                .andExpect(content().string(containsString("✕ entfernen")))
                .andExpect(content().string(matchesRegex("(?s).*class=\"nav-search\"\\s+open.*")));
        mvc.perform(get("/stories"))
                .andExpect(content().string(not(containsString("Suche: <strong>"))));
    }

    @Test
    void filterEingeklapptMitDatumsbereichNurBeiBedarf() throws Exception {
        mvc.perform(get("/stories"))
                .andExpect(content().string(containsString("<details class=\"filter-box\">")))
                .andExpect(content().string(containsString("<label class=\"date-range\">Von")));
        // Detail: Filter eingeklappt mit den wählbaren Merkmalen; offen, wenn einer gesetzt ist
        mvc.perform(get("/stories/505"))
                .andExpect(content().string(matchesRegex("(?s).*<details class=\"filter-box\"\\s*>.*")))
                .andExpect(content().string(containsString(">Quelle, Sprache, Land</small>")));
        mvc.perform(get("/stories/505").param("quelle", "srf"))
                .andExpect(content().string(matchesRegex("(?s).*<details class=\"filter-box\"\\s+open.*")));
    }
}
