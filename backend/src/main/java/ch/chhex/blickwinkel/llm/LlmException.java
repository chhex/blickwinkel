package ch.chhex.blickwinkel.llm;

/** Ein Sprachmodell hat nicht geliefert; die Meldung ist für die Anzeige gedacht. */
public class LlmException extends RuntimeException {

    public LlmException(String message) {
        super(message);
    }

    public LlmException(String message, Throwable cause) {
        super(message, cause);
    }
}
