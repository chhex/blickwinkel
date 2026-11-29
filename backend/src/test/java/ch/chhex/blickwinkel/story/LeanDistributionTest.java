package ch.chhex.blickwinkel.story;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

import ch.chhex.blickwinkel.source.Lean;

class LeanDistributionTest {

    @Test
    void zaehltNachAusrichtung() {
        var d = LeanDistribution.of(Arrays.asList(Lean.MITTE_LINKS, Lean.MITTE_LINKS, Lean.RECHTS,
                Lean.KEINE, null));
        assertEquals(new LeanDistribution(0, 2, 0, 0, 1, 1, 1), d);
        assertEquals(3, d.directional());
    }

    @Test
    void tendenzErstAbDreiStimmenUndZweiDritteln() {
        assertNull(new LeanDistribution(0, 2, 0, 0, 0, 3, 3).tendency(), "nur 2 Stimmen mit Richtung");
        assertEquals("links", new LeanDistribution(1, 1, 1, 0, 0, 0, 0).tendency(), "2 von 3 links");
        assertNull(new LeanDistribution(1, 1, 1, 1, 0, 0, 0).tendency(), "2 von 4 ist keine Tendenz");
        assertEquals("rechts", new LeanDistribution(0, 0, 1, 2, 3, 0, 0).tendency());
        assertNull(new LeanDistribution(0, 0, 5, 0, 0, 0, 0).tendency(), "alles Mitte");
    }

    @Test
    void abschnitteLinksNachRechtsNurMitStimmen() {
        var segs = new LeanDistribution(1, 0, 2, 0, 1, 0, 0).segments();
        assertEquals(List.of("links", "mitte", "rechts"), segs.stream().map(LeanDistribution.Segment::label).toList());
        assertEquals(List.of(25.0, 50.0, 25.0), segs.stream().map(LeanDistribution.Segment::percent).toList());
        assertEquals(List.of(2, 0, 2), segs.stream().map(LeanDistribution.Segment::distance).toList());
        assertEquals(List.of(), LeanDistribution.EMPTY.segments());
    }

    @Test
    void divergierendMitGeteilterMitte() {
        var d = new LeanDistribution(1, 0, 2, 0, 1, 0, 0);
        assertEquals(List.of(25.0, 25.0), d.leftHalf().stream().map(LeanDistribution.Segment::percent).toList());
        assertEquals(List.of(25.0, 25.0), d.rightHalf().stream().map(LeanDistribution.Segment::percent).toList());
        // Mitte nur einmal beschriftet
        assertEquals(List.of(true, true), d.leftHalf().stream().map(LeanDistribution.Segment::labeled).toList());
        assertEquals(List.of(false, true), d.rightHalf().stream().map(LeanDistribution.Segment::labeled).toList());
        // nur rechts: linke Hälfte leer, rechte voll
        var r = new LeanDistribution(0, 0, 0, 1, 2, 0, 0);
        assertEquals(List.of(), r.leftHalf());
        assertEquals(100.0, r.rightHalf().stream().mapToDouble(LeanDistribution.Segment::percent).sum(), 1e-9);
    }

    @Test
    void beschreibungFuerTooltip() {
        assertEquals("Stimmen: 2 mitte-links, 1 rechts · 1 ohne Richtung · 1 nicht eingeordnet",
                new LeanDistribution(0, 2, 0, 0, 1, 1, 1).describe());
        assertEquals("keine Stimmen mit Richtung · 2 ohne Richtung", new LeanDistribution(0, 0, 0, 0, 0, 2, 0).describe());
    }
}
