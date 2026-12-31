package org.poc.rag.ask.domain;

import java.nio.charset.StandardCharsets;

public record Document(DocumentId id, String title, String text, String source) {

    private static final int MAX_TITLE = 10_000;
    private static final int MAX_SOURCE = 100;
    private static final int MAX_TEXT_BYTES = 200 * 1024;
    private static final int EMBEDDED_TITLE = 120;

    public Document {
        Texts.requireReadable("title", title);
        Texts.requireAtMost("title", title, MAX_TITLE);
        Texts.requireReadable("source", source);
        Texts.requireAtMost("source", source, MAX_SOURCE);
        Texts.requireReadable("text", text);
        if (text.getBytes(StandardCharsets.UTF_8).length > MAX_TEXT_BYTES) {
            throw new DocumentTooLargeException(MAX_TEXT_BYTES);
        }
    }

    /** What the embedding model reads for a chunk: titles run to thousands of characters and would fill a chunk on their own. */
    public String embeddingInput(final Chunk chunk) {
        final var end = Texts.wholeCharacters(title, Math.min(title.length(), EMBEDDED_TITLE));
        return title.substring(0, end) + "\n" + chunk.text();
    }
}
