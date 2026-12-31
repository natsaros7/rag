package org.poc.rag.ask.domain;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

public final class Chunker {

    private static final List<List<String>> BREAKS = List.of(List.of("\n\n"), List.of("\n"), List.of(". ", "! ", "? "));

    private Chunker() {
    }

    /** The chunks joined again are exactly the text. */
    public static List<Chunk> split(final String text) {
        final var chunks = new ArrayList<Chunk>();
        var rest = text;
        while (rest.length() > Chunk.MAX_LENGTH) {
            final var cut = cut(rest, Chunk.MAX_LENGTH);
            chunks.add(new Chunk(rest.substring(0, cut)));
            rest = rest.substring(cut);
        }
        if (!rest.isEmpty()) {
            chunks.add(new Chunk(rest));
        }
        return List.copyOf(chunks);
    }

    /** Looks in the second half first: a paragraph that ends early would leave a tiny chunk with little meaning. */
    static int cut(final String text, final int limit) {
        return Stream.of(limit / 2, 0)
                .flatMap(from -> BREAKS.stream().map(ends -> lastBreak(text, ends, from, limit)))
                .filter(cut -> cut > 0)
                .findFirst()
                .orElseGet(() -> Texts.wholeCharacters(text, limit));
    }

    /** The position after the last break that ends in (from, limit], or 0. */
    private static int lastBreak(final String text, final List<String> breaks, final int from, final int limit) {
        return breaks.stream()
                .filter(end -> text.lastIndexOf(end, limit - end.length()) >= 0)
                .mapToInt(end -> text.lastIndexOf(end, limit - end.length()) + end.length())
                .filter(cut -> cut > from)
                .max().orElse(0);
    }
}
