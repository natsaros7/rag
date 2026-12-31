package org.poc.rag.ask.domain;

/** The message goes to the client and into logs, so it names the field and the rule, never the value. */
public class InvalidInputException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public InvalidInputException(final String message) {
        super(message);
    }
}
