package org.poc.rag.ask.application.port.out;

public class ModelUnavailableException extends RuntimeException {

    public ModelUnavailableException(final String message) {
        super(message);
    }

    public ModelUnavailableException(final String message, final Throwable cause) {
        super(message, cause);
    }
}
