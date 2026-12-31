package org.poc.rag.ask.domain;

import java.util.List;

public record Chunk(String text) {

    static final int MAX_LENGTH = 1200;
    private static final int MIN_HALVED = 50;

    public Chunk {
        if (text.isEmpty() || text.length() > MAX_LENGTH) {
            throw new IllegalArgumentException("a chunk has 1 to " + MAX_LENGTH + " characters, not " + text.length());
        }
    }

    public boolean canHalve() {
        return text.length() >= MIN_HALVED;
    }

    public List<Chunk> halves() {
        if (!canHalve()) {
            throw new IllegalStateException("a chunk under " + MIN_HALVED + " characters is not halved");
        }
        final var cut = Chunker.cut(text, text.length() / 2);
        return List.of(new Chunk(text.substring(0, cut)), new Chunk(text.substring(cut)));
    }
}
