package ch.chhex.blickwinkel.ui;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.EnumSet;
import java.util.Set;
import java.util.stream.Collectors;

import ch.chhex.blickwinkel.category.Rubric;

import ch.chhex.blickwinkel.story.StoryFilter;
import ch.chhex.blickwinkel.story.StorySort;

/**
 * Übersetzt die URL-Parameter der Story-Übersicht in einen {@link StoryFilter}.
 *
 * <p>Regeln: Ist «von» oder «bis» gesetzt, gilt der Datumsbereich (Schweizer Zeit, «bis»
 * einschliesslich) und der feste Zeitraum wird ignoriert ({@code hours = 0}). Sonst gilt
 * «die letzten N Stunden». Vertauschte Daten werden getauscht.</p>
 */
record StoryListParams(int hours, LocalDate von, LocalDate bis, int minVoices, String q, StorySort sort,
        Set<Rubric> rubriken) {

    static final int DEFAULT_HOURS = 6;
    static final int LIMIT = 200;

    /** Weit genug zurück für «von» ohne Angabe; älter sind die Daten nicht. */
    private static final OffsetDateTime EARLIEST = OffsetDateTime.of(2020, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC);

    static StoryListParams of(int hours, LocalDate von, LocalDate bis, int minVoices, String q, String sort) {
        return of(hours, von, bis, minVoices, q, sort, null);
    }

    /** Wie oben, dazu Rubriken als Codes (z.B. «politik»); unbekannte fallen weg. */
    static StoryListParams of(int hours, LocalDate von, LocalDate bis, int minVoices, String q, String sort,
            Collection<String> rubrik) {
        if (von != null && bis != null && von.isAfter(bis)) {
            LocalDate tmp = von;
            von = bis;
            bis = tmp;
        }
        boolean range = von != null || bis != null;
        int h = range ? 0 : (hours > 0 ? hours : DEFAULT_HOURS);
        String query = q == null || q.isBlank() ? null : q.trim();
        // Standard: «Im Trend»; ausdrücklich gewählte oder unbekannte Codes wie bisher
        StorySort order = sort == null || sort.isBlank() ? StorySort.TREND : StorySort.fromCode(sort);
        if (range && order == StorySort.TREND) {
            order = StorySort.NEU; // Trend bezieht sich auf jetzt, nicht auf einen vergangenen Zeitraum
        }
        Set<Rubric> rubriken = rubrik == null ? Set.of()
                : rubrik.stream().map(Rubric::fromCode).flatMap(java.util.Optional::stream)
                        .collect(Collectors.toCollection(() -> EnumSet.noneOf(Rubric.class)));
        return new StoryListParams(h, von, bis, Math.max(minVoices, 1), query, order, rubriken);
    }

    /** Gewählte Rubriken als Codes, für das Formular. */
    Set<String> rubrikCodes() {
        return rubriken.stream().map(Rubric::code).collect(Collectors.toSet());
    }

    boolean isRange() {
        return von != null || bis != null;
    }

    StoryFilter toFilter(OffsetDateTime now) {
        OffsetDateTime from;
        OffsetDateTime to;
        if (isRange()) {
            from = von == null ? EARLIEST : von.atStartOfDay(Formats.ZONE).toOffsetDateTime();
            to = bis == null ? now : bis.plusDays(1).atStartOfDay(Formats.ZONE).toOffsetDateTime();
        } else {
            from = now.minusHours(hours);
            to = now;
        }
        return new StoryFilter(from, to, minVoices, q, sort, LIMIT, rubriken);
    }
}
