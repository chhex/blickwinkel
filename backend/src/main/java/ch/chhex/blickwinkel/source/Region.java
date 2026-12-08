package ch.chhex.blickwinkel.source;

import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Herkunftsregion einer Quelle, aus ihrem Land (ISO-Code in sources.yml). Grundlage für den
 * Regionen-Filter der Übersicht: «Stories, an denen Quellen aus dieser Region beteiligt sind».
 * Ein Land, das hier fehlt, gehört zu keiner Region und wird nur ohne Regionen-Filter gezeigt.
 */
public enum Region {
    SCHWEIZ("ch", "Schweiz", Set.of("CH", "LI")),
    DACH("de", "Deutschland/Österreich", Set.of("DE", "AT")),
    EUROPA("europa", "übriges Europa", Set.of("GB", "IE", "FR", "BE", "NL", "LU", "IT", "ES", "PT", "DK", "SE",
            "NO", "FI", "IS", "PL", "CZ", "SK", "HU", "SI", "HR", "RO", "BG", "GR", "EE", "LV", "LT", "UA", "RU")),
    USA("usa", "USA", Set.of("US")),
    LATEINAMERIKA("latam", "Lateinamerika", Set.of("MX", "GT", "HN", "SV", "NI", "CR", "PA", "CU", "DO", "PR", "HT",
            "CO", "VE", "EC", "PE", "BO", "CL", "AR", "UY", "PY", "BR")),
    ASIEN("asien", "Asien", Set.of("JP", "CN", "HK", "TW", "KR", "IN", "SG", "ID", "TH", "VN", "MY", "PH"));

    private final String code;
    private final String label;
    private final Set<String> countries;

    Region(String code, String label, Set<String> countries) {
        this.code = code;
        this.label = label;
        this.countries = countries;
    }

    public String code() {
        return code;
    }

    public String label() {
        return label;
    }

    public Set<String> countries() {
        return countries;
    }

    /** Für SQL: Länder mit Komma getrennt, sortiert. */
    public String countryList() {
        return countries.stream().sorted().collect(Collectors.joining(","));
    }

    /** Unbekannt oder leer: leer. */
    public static Optional<Region> fromCode(String code) {
        if (code == null) {
            return Optional.empty();
        }
        String c = code.trim().toLowerCase(Locale.ROOT);
        return Arrays.stream(values()).filter(r -> r.code.equals(c)).findFirst();
    }

    /** Region eines Landes oder leer. */
    public static Optional<Region> of(String country) {
        if (country == null) {
            return Optional.empty();
        }
        String c = country.trim().toUpperCase(Locale.ROOT);
        return Arrays.stream(values()).filter(r -> r.countries.contains(c)).findFirst();
    }
}
