package org.poc.rag.ask.application.port.out;

public class TextTooLongException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public TextTooLongException() {
        super("a text is too long for the embedding model");
    }
}
