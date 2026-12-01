package ch.chhex.blickwinkel.ui;

import java.util.List;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import ch.chhex.blickwinkel.category.CategorizationService;
import ch.chhex.blickwinkel.scoring.ArticleJudge;
import ch.chhex.blickwinkel.scoring.Criterion;
import ch.chhex.blickwinkel.scoring.JudgeException;
import ch.chhex.blickwinkel.scoring.JudgeProbeService;
import ch.chhex.blickwinkel.translation.TranslationService;

/**
 * Gutachter-Vergleich: welche Gutachter es gibt, was sie können, und ein Probelauf eines
 * bezahlten Gutachters neben den Regeln, mit Verbrauch und Kosten.
 */
@Controller
public class JudgeController {

    /** Für die Tabelle «was kann welcher Gutachter», in dieser Reihenfolge. */
    public record CriterionUi(Criterion criterion, String label) {
    }

    static final List<CriterionUi> CRITERIA = List.of(
            new CriterionUi(Criterion.CLICKBAIT, "Clickbait"),
            new CriterionUi(Criterion.TONE, "Tonalität"),
            new CriterionUi(Criterion.OBJECTIVITY, "Objektivität 1–5"),
            new CriterionUi(Criterion.OPINION_AS_NEWS, "Meinung als Nachricht"),
            new CriterionUi(Criterion.ONE_SIDED, "Einseitig"),
            new CriterionUi(Criterion.FRAMING, "Kampfbegriffe"));

    private final JudgeProbeService probes;
    private final List<ArticleJudge> judges;
    private final TranslationService translations;
    private final CategorizationService categories;

    public JudgeController(JudgeProbeService probes, List<ArticleJudge> judges, TranslationService translations,
            CategorizationService categories) {
        this.probes = probes;
        this.judges = judges;
        this.translations = translations;
        this.categories = categories;
    }

    @ModelAttribute("translation")
    public UiController.TranslationUi translation() {
        return new UiController.TranslationUi(translations.isEnabled(), translations.targetLanguages());
    }

    @GetMapping("/status/gutachter")
    public String page(@RequestParam(name = "lauf", required = false) Long runId, Model model) {
        var runs = probes.runs(20);
        Long shown = runId != null ? runId : runs.isEmpty() ? null : runs.get(0).id();
        var detail = shown == null ? null : probes.detail(shown).orElse(null);
        model.addAttribute("judges", judges.stream()
                .sorted((a, b) -> a.id().equals("regeln") ? -1 : b.id().equals("regeln") ? 1 : a.id().compareTo(b.id()))
                .toList());
        model.addAttribute("criteria", CRITERIA);
        model.addAttribute("categories", categories.overview());
        model.addAttribute("probeJudges", probes.probeJudges());
        model.addAttribute("probeSize", probes.probeSize());
        model.addAttribute("running", probes.isRunning());
        model.addAttribute("runs", runs);
        model.addAttribute("detail", detail);
        if (detail != null) {
            model.addAttribute("probeJudge", probes.judge(detail.run().judge()).orElse(null));
            model.addAttribute("perDay", probes.articlesPerDay());
        }
        return "judges";
    }

    @PostMapping("/status/gutachter/probelauf")
    public String probe(@RequestParam String gutachter, RedirectAttributes redirect) {
        try {
            long runId = probes.probe(gutachter);
            return "redirect:/status/gutachter?lauf=" + runId;
        } catch (JudgeException e) {
            redirect.addFlashAttribute("error", e.getMessage());
            return "redirect:/status/gutachter";
        }
    }
}
