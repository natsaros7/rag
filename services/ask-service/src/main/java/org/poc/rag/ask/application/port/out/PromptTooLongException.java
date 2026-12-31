package org.poc.rag.ask.application.port.out;

/** Trying again does not help, unlike with {@link ModelUnavailableException}. */
public class PromptTooLongException extends RuntimeException {

    public PromptTooLongException() {
        super("the question and its passages are too long for the language model");
    }
}
