package org.poc.rag.ask.domain;

import java.util.regex.Pattern;

public record DocumentId(String value) {

    private static final Pattern VALID = Pattern.compile("[A-Za-z0-9_-]{1,100}");

    public DocumentId {
        if (value == null || !VALID.matcher(value).matches()) {
            throw new InvalidInputException("id must be 1 to 100 letters, digits, '_' or '-'");
        }
    }
}
