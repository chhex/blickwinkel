package ch.chhex.blickwinkel.category;

import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;

/** Rubrik einer Story. Der Code steht in der Datenbank (story_category.rubric) und in der URL. */
public enum Rubric {
    POLITIK("politik", "Politik"),
    WIRTSCHAFT("wirtschaft", "Wirtschaft"),
    GESELLSCHAFT("gesellschaft", "Gesellschaft"),
    SPORT("sport", "Sport"),
    KULTUR("kultur", "Kultur"),
    WISSENSCHAFT("wissenschaft", "Wissenschaft/Technik"),
    UNGLUECK("unglueck", "Unglück/Verbrechen"),
    VERMISCHTES("vermischtes", "Vermischtes");

    private final String code;
    private final String label;

    Rubric(String code, String label) {
        this.code = code;
        this.label = label;
    }

    public String code() {
        return code;
    }

    public String label() {
        return label;
    }

    /** Unbekannt oder leer: leer. */
    public static Optional<Rubric> fromCode(String code) {
        if (code == null) {
            return Optional.empty();
        }
        String c = code.trim().toLowerCase(Locale.ROOT);
        return Arrays.stream(values()).filter(r -> r.code.equals(c)).findFirst();
    }
}
