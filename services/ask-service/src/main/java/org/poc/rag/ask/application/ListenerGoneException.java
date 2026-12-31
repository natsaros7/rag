package org.poc.rag.ask.application;

/** Thrown by an {@link AnswerListener} whose client has left. */
public class ListenerGoneException extends RuntimeException {

    public ListenerGoneException(final Throwable cause) {
        super(cause);
    }
}
