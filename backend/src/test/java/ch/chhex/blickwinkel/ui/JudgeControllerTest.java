package ch.chhex.blickwinkel.ui;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import ch.chhex.blickwinkel.category.CategorizationService;
import ch.chhex.blickwinkel.category.CategorizationService.Overview;
import ch.chhex.blickwinkel.category.CategorizationService.RubricCount;
import ch.chhex.blickwinkel.category.Rubric;
import ch.chhex.blickwinkel.scoring.ArticleScorer.ClickbaitLevel;
import ch.chhex.blickwinkel.scoring.ArticleScorer.ToneLevel;
import ch.chhex.blickwinkel.scoring.Criterion;
import ch.chhex.blickwinkel.scoring.JudgeProbeService;
import ch.chhex.blickwinkel.scoring.JudgeProbeService.Agreement;
import ch.chhex.blickwinkel.scoring.JudgeProbeService.Row;
import ch.chhex.blickwinkel.scoring.JudgeProbeService.Run;
import ch.chhex.blickwinkel.scoring.JudgeProbeService.RunDetail;
import ch.chhex.blickwinkel.scoring.Judgement;
import ch.chhex.blickwinkel.scoring.RulesJudge;
import ch.chhex.blickwinkel.translation.TranslationService;

/** Rendert /status/gutachter mit Beispieldaten (Gutachter, Rubriken, ein Probelauf). */
@WebMvcTest(JudgeController.class)
@Import(Formats.class)
class JudgeControllerTest {

    private static final OffsetDateTime T = OffsetDateTime.of(2026, 12, 1, 19, 16, 0, 0, ZoneOffset.UTC);

    @Autowired
    MockMvc mvc;

    @MockitoBean
    JudgeProbeService probes;

    @MockitoBean
    TranslationService translations;

    @MockitoBean
    CategorizationService categories;

    @MockitoBean
    RulesJudge rules;

    @BeforeEach
    void beispieldaten() {
        when(rules.id()).thenReturn("regeln");
        when(rules.label()).thenReturn("Regeln (Stufe 1)");
        when(rules.version()).thenReturn("3f2a9c1b0d4e");
        when(rules.available()).thenReturn(true);
        when(rules.criteria()).thenReturn(EnumSet.of(Criterion.CLICKBAIT, Criterion.TONE, Criterion.FRAMING));
        when(probes.probeJudges()).thenReturn(List.of());
        when(probes.probeSize()).thenReturn(50);
        when(translations.isEnabled()).thenReturn(true);
        when(translations.targetLanguages()).thenReturn(List.of("de", "en", "es"));
        when(categories.overview()).thenReturn(new Overview(true, "anthropic/claude-haiku-5-5/low",
                List.of(new RubricCount(Rubric.POLITIK, 120, 2), new RubricCount(Rubric.SPORT, 40, 0)),
                96, 800, 0.0421, 1, "Zu viele Anfragen oder Ausgabenlimit erreicht (HTTP 429)."));

        var run = new Run(7, "anthropic", "claude-haiku-5-5/low", T, 2, 12290, 3914, 0.0032, null);
        var r1 = new Judgement(1, true, ClickbaitLevel.KEIN, ToneLevel.SACHLICH, null, null, null, 0, 0, List.of());
        var c1 = new Judgement(1, true, ClickbaitLevel.LEICHT, ToneLevel.SACHLICH, 4, false, true, 0, 0,
                List.of("Neugierlücke «Das steckt dahinter»"));
        var rows = List.of(new Row(1, "https://az.ch/1", "Das sind die Schweizer Wörter des Jahres", null, "de", 5,
                "aargauer", "Aargauer Zeitung", r1, c1));
        when(probes.runs(anyInt())).thenReturn(List.of(run));
        when(probes.detail(anyLong())).thenReturn(Optional.of(new RunDetail(run, rows, Agreement.of(rows))));
        when(probes.judge(anyString())).thenReturn(Optional.empty());
        when(probes.articlesPerDay()).thenReturn(4326.0);
    }

    @Test
    void seiteMitRubrikenUndProbelauf() throws Exception {
        mvc.perform(get("/status/gutachter"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Regeln (Stufe 1)")))
                .andExpect(content().string(containsString("anthropic/claude-haiku-5-5/low")))
                .andExpect(content().string(not(containsString("Wissenschaft/Technik"))))
                .andExpect(content().string(containsString("Letzte 30 Tage: 96 Anfragen, 800 Stories, $0.0421, 1 Fehler")))
                .andExpect(content().string(containsString("Letzter Fehler: Zu viele Anfragen")))
                .andExpect(content().string(containsString("Das sind die Schweizer Wörter des Jahres")))
                .andExpect(content().string(containsString("Neugierlücke «Das steckt dahinter»")))
                .andExpect(content().string(containsString("4/5")));
    }

    @Test
    void ohneAnbieterHinweis() throws Exception {
        when(categories.overview()).thenReturn(new Overview(false, "anthropic/", List.of(), 0, 0, 0, 0, null));
        mvc.perform(get("/status/gutachter"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Nicht eingerichtet: ohne API-Schlüssel gibt es keine Rubriken")));
    }
}
