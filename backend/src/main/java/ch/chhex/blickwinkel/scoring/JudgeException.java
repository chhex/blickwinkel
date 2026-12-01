package ch.chhex.blickwinkel.scoring;

/** Ein Gutachter konnte nicht urteilen; die Meldung ist für die Anzeige gedacht. */
public class JudgeException extends RuntimeException {

    public JudgeException(String message) {
        super(message);
    }

    public JudgeException(String message, Throwable cause) {
        super(message, cause);
    }
}
