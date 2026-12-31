package org.poc.rag.ask.application;

public class TextNotEmbeddableException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public TextNotEmbeddableException() {
        super("the text has a part that the embedding model cannot read");
    }
}
