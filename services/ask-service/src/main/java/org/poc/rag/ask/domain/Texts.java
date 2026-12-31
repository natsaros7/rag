package org.poc.rag.ask.domain;

final class Texts {

    private Texts() {
    }

    /** Postgres cannot store a NUL character, and half a surrogate pair has no UTF-8 form. Both arrive through JSON escapes. */
    static String requireReadable(final String field, final String value) {
        if (value == null || value.isBlank()) {
            throw new InvalidInputException(field + " must not be blank");
        }
        if (value.codePoints().anyMatch(c -> c == 0 || (c >= Character.MIN_SURROGATE && c <= Character.MAX_SURROGATE))) {
            throw new InvalidInputException(field + " contains characters that cannot be stored");
        }
        return value;
    }

    static void requireAtMost(final String field, final String value, final int maxLength) {
        if (value.length() > maxLength) {
            throw new InvalidInputException(field + " must be at most " + maxLength + " characters");
        }
    }

    /** The largest cut at or below {@code end} that does not separate a surrogate pair. */
    static int wholeCharacters(final String text, final int end) {
        final var splitsPair = end > 0 && end < text.length()
                && Character.isHighSurrogate(text.charAt(end - 1)) && Character.isLowSurrogate(text.charAt(end));
        return splitsPair ? end - 1 : end;
    }
}
