package ch.chhex.blickwinkel.category;

/** Kategorisieren fehlgeschlagen; die Meldung ist für Log und Statusseite gedacht. */
public class CategorizerException extends RuntimeException {

    public CategorizerException(String message, Throwable cause) {
        super(message, cause);
    }
}
