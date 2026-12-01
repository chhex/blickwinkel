package ch.chhex.blickwinkel.category;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

class CategoryPolicyTest {

    @Test
    void spracheNurBeiBewertetenRubrikenUndNieBeiSensiblen() {
        var p = CategoryPolicy.of(List.of("politik", "unglueck", "gibtsnicht"));
        assertTrue(p.languageShown(null));   // nicht kategorisiert: wie bisher
        assertTrue(p.languageShown(new StoryCategory(Rubric.POLITIK, false, null)));
        assertFalse(p.languageShown(new StoryCategory(Rubric.POLITIK, true, "Attentat, Trauer")));
        assertFalse(p.languageShown(new StoryCategory(Rubric.SPORT, false, null)));
        assertTrue(p.languageShown(new StoryCategory(Rubric.UNGLUECK, false, null)));
        assertEquals("politik,unglueck", p.judgedCodes());
    }

    @Test
    void standardOhneKonfiguration() {
        var p = CategoryPolicy.of(null);
        assertTrue(p.languageShown(new StoryCategory(Rubric.GESELLSCHAFT, false, null)));
        assertFalse(p.languageShown(new StoryCategory(Rubric.KULTUR, false, null)));
        assertEquals("", CategoryPolicy.of(List.of()).judgedCodes());
    }

    @Test
    void rubrikAusCode() {
        assertEquals(Rubric.UNGLUECK, Rubric.fromCode(" Unglueck ").orElseThrow());
        assertTrue(Rubric.fromCode("wetter").isEmpty());
        assertEquals(null, StoryCategory.of(null, null, null));
    }
}
