package ch.chhex.blickwinkel.scoring;

/** Was ein Gutachter beurteilen kann. Was er nicht kann, bleibt in {@link Judgement} leer. */
public enum Criterion {
    CLICKBAIT,
    TONE,
    OBJECTIVITY,
    OPINION_AS_NEWS,
    ONE_SIDED,
    FRAMING
}
