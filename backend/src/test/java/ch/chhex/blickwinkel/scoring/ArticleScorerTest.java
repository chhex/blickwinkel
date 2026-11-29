package ch.chhex.blickwinkel.scoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import ch.chhex.blickwinkel.scoring.ArticleScorer.ClickbaitLevel;
import ch.chhex.blickwinkel.scoring.ArticleScorer.ToneLevel;

class ArticleScorerTest {

    private static final ArticleScorer SCORER = new ArticleScorer(LanguageRules.fromMap("test", Map.of(
            "languages", Map.of("de", Map.of(
                    "clickbait", Map.of(
                            "phrases", List.of("das steckt dahinter"),
                            "triggers", List.of("irre", "eklat*")),
                    "evaluative", List.of("skandal*", "endlich"),
                    "opinion", List.of("es ist zeit"),
                    "framing", Map.of("migration", Map.of(
                            "left", List.of("geflüchtete*"),
                            "right", List.of("asylant*", "illegale migration"))))))));

    @Test
    void sachlicheMeldung() {
        var s = SCORER.score("Bundesrat beschliesst Massnahmen gegen Teuerung", "Die Regierung reagiert.", "de");
        assertTrue(s.supported());
        assertEquals(ClickbaitLevel.KEIN, s.clickbait());
        assertEquals(ToneLevel.SACHLICH, s.tone());
        assertEquals(List.of(), s.reasons());
    }

    @Test
    void clickbaitMitWendungFormUndReizwort() {
        var s = SCORER.score("Eklat im Parlament: Das steckt dahinter!", null, "de");
        assertEquals(4, s.clickbaitPoints(), s.reasons().toString());
        assertEquals(ClickbaitLevel.CLICKBAIT, s.clickbait());
        assertTrue(s.reasons().contains("Clickbait: «das steckt dahinter»"));
        assertTrue(s.reasons().contains("Clickbait: «eklat…»"));
        assertTrue(s.reasons().contains("Clickbait: Ausrufezeichen"));
    }

    @Test
    void wortgrenzenUndAkzente() {
        // «irre» nicht in «Irreführung»; «skandal*» trifft «skandalös» auch ohne Akzent
        var s = SCORER.score("Irreführung bei Werbung", "Ein skandalos teures Angebot", "de");
        assertEquals(0, s.clickbaitPoints());
        assertEquals(1, s.tonePoints(), s.reasons().toString());
    }

    @Test
    void frageUndZahlAberKeineJahreszahl() {
        assertEquals(1, SCORER.score("Kommt jetzt die Wende?", null, "de").clickbaitPoints());
        assertEquals(1, SCORER.score("7 Gründe für den Wechsel", null, "de").clickbaitPoints());
        assertEquals(0, SCORER.score("2026: Das Jahr in Zahlen", null, "de").clickbaitPoints());
    }

    @Test
    void tonalitaetUndMeinung() {
        var s = SCORER.score("Es ist Zeit für einen Neuanfang", "Endlich handelt der Bund, ein Skandal bleibt.", "de");
        assertEquals(3, s.tonePoints(), s.reasons().toString());
        assertEquals(ToneLevel.WERTEND, s.tone());
        // Meinungsmarker zählen nur im Titel
        assertEquals(0, SCORER.score("Neuanfang", "Es ist Zeit, sagt die Ministerin", "de").tonePoints());
    }

    @Test
    void ironieAnfuehrungszeichenAberKeinZitattitel() {
        assertEquals(1, SCORER.score("Die «Experten» haben wieder gesprochen", null, "de").tonePoints());
        assertEquals(0, SCORER.score("«Wir sind bereit»", null, "de").tonePoints());
    }

    @Test
    void kampfbegriffeMitRichtung() {
        var s = SCORER.score("Asylanten und illegale Migration", "Auch Geflüchtete betroffen", "de");
        assertEquals(1, s.framingLeft());
        assertEquals(2, s.framingRight());
        assertTrue(s.reasons().contains("Wortwahl rechts codiert: «asylant…»"));
        assertEquals(ToneLevel.SACHLICH, s.tone(), "Kampfbegriffe zählen nicht für den Ton");
    }

    @Test
    void spracheOhneRegeln() {
        var s = SCORER.score("Un scandale absolu !", null, "fr");
        assertFalse(s.supported());
        assertEquals(null, s.clickbait());
    }

    @Test
    void tippfehlerInDenRegelnFallenAuf() {
        var e = assertThrows(IllegalStateException.class, () -> LanguageRules.fromMap("x", Map.of(
                "languages", Map.of("de", Map.of("evaluativ", List.of("skandal*"))))));
        assertTrue(e.getMessage().contains("unbekannter Schlüssel «evaluativ»"), e.getMessage());
    }
}
