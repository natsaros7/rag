package org.poc.rag.ask.domain;

public class DocumentTooLargeException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public DocumentTooLargeException(final int maxBytes) {
        super("text must be at most " + maxBytes + " bytes of UTF-8");
    }
}
