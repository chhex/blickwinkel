package ch.chhex.blickwinkel.scoring;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/** Text für die Regelsuche: klein, ohne Akzente, einheitliche Apostrophe, einfache Leerzeichen. */
final class TextNorm {

    private static final Pattern MARKS = Pattern.compile("\\p{M}+");
    private static final Pattern SPACES = Pattern.compile("\\s+");

    private TextNorm() {
    }

    static String normalize(String text) {
        if (text == null) {
            return "";
        }
        String s = Normalizer.normalize(text, Normalizer.Form.NFD);
        s = MARKS.matcher(s).replaceAll("");
        s = s.replace('’', '\'').replace('‘', '\'').replace('`', '\'');
        s = SPACES.matcher(s).replaceAll(" ").strip();
        return s.toLowerCase(Locale.ROOT);
    }
}
