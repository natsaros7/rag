package org.poc.rag.ask.application.port.out;

public class EmbedderUnavailableException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public EmbedderUnavailableException(final String message) {
        super(message);
    }

    public EmbedderUnavailableException(final String message, final Throwable cause) {
        super(message, cause);
    }
}
