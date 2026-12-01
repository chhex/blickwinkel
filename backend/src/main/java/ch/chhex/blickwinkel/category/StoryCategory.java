package ch.chhex.blickwinkel.category;

/**
 * Rubrik einer Story und ob sie sensibel ist (Tod, Unglück mit Opfern, Gewalttat aus Sicht der
 * Opfer). {@code reason}: kurze Begründung auf Deutsch, für den Tooltip.
 */
public record StoryCategory(Rubric rubric, boolean sensitive, String reason) {

    /** Aus den Spalten von story_category; null, wenn (noch) nicht kategorisiert. */
    public static StoryCategory of(String rubricCode, Boolean sensitive, String reason) {
        return Rubric.fromCode(rubricCode)
                .map(r -> new StoryCategory(r, Boolean.TRUE.equals(sensitive), reason))
                .orElse(null);
    }
}
