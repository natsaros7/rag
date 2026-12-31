package org.poc.rag.ask.domain;

public record Question(String text) {

    private static final int MIN_LENGTH = 3;
    private static final int MAX_LENGTH = 1000;

    public Question {
        text = Texts.requireReadable("question", text).strip();
        if (text.length() < MIN_LENGTH) {
            throw new InvalidInputException("question must be at least " + MIN_LENGTH + " characters");
        }
        Texts.requireAtMost("question", text, MAX_LENGTH);
    }
}
