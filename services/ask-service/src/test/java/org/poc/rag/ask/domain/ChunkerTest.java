package org.poc.rag.ask.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.stream.Collectors;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.Tuple;
import org.junit.jupiter.api.Test;

class ChunkerTest {

    @Test
    void should_returnOneChunk_when_textFits() {
        assertThat(texts("a".repeat(1200))).containsExactly("a".repeat(1200));
    }

    @Test
    void should_cutAtLimit_when_textIsOneGiantWord() {
        assertThat(texts("a".repeat(2500))).extracting(String::length).containsExactly(1200, 1200, 100);
    }

    @Test
    void should_cutAfterParagraph_when_lineAndSentenceComeLater() {
        final var first = "a".repeat(700) + "\n\n";
        final var rest = "b".repeat(200) + "\n" + "c".repeat(200) + ". " + "d".repeat(400);
        assertThat(texts(first + rest)).containsExactly(first, rest);
    }

    @Test
    void should_cutAfterLine_when_noParagraphEnds() {
        final var first = "a".repeat(700) + "\n";
        final var rest = "b".repeat(300) + ". " + "c".repeat(400);
        assertThat(texts(first + rest)).containsExactly(first, rest);
    }

    @Test
    void should_cutAfterSentence_when_noLineEnds() {
        final var first = "a".repeat(700) + "? ";
        assertThat(texts(first + "b".repeat(900))).containsExactly(first, "b".repeat(900));
    }

    @Test
    void should_preferLaterSentence_when_paragraphEndsInFirstHalf() {
        final var first = "a".repeat(20) + "\n\n" + "b".repeat(900) + ". ";
        assertThat(texts(first + "c".repeat(900))).containsExactly(first, "c".repeat(900));
    }

    @Test
    void should_useEarlyBreak_when_secondHalfHasNone() {
        final var first = "a".repeat(20) + "\n\n";
        assertThat(texts(first + "b".repeat(1190))).containsExactly(first, "b".repeat(1190));
    }

    @Test
    void should_keepLineBreaks_when_textIsOnlyLineBreaks() {
        assertThat(texts("\n".repeat(1300))).extracting(String::length).containsExactly(1200, 100);
    }

    @Test
    void should_notSplitEmoji_when_itSitsOnTheLimit() {
        final var text = "a".repeat(1199) + "😀" + "b";
        assertThat(texts(text)).containsExactly("a".repeat(1199), "😀b");
    }

    @Test
    void should_halveNearTheMiddle_when_sentenceEndsThere() {
        final var halves = new Chunk("a".repeat(500) + ". " + "b".repeat(698)).halves();
        assertThat(halves).extracting(Chunk::text).containsExactly("a".repeat(500) + ". ", "b".repeat(698));
    }

    @Test
    void should_refuseToHalve_when_under50Characters() {
        assertThat(new Chunk("a".repeat(50)).canHalve()).isTrue();
        final var small = new Chunk("a".repeat(49));
        assertThat(small.canHalve()).isFalse();
        assertThatThrownBy(small::halves).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void should_refuseChunk_when_emptyOrOverLimit() {
        assertThatThrownBy(() -> new Chunk("")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Chunk("a".repeat(1201))).isInstanceOf(IllegalArgumentException.class);
    }

    @Property
    void should_keepEveryCharacter_when_textIsRandom(@ForAll("texts") final String text) {
        final var chunks = Chunker.split(text);
        assertThat(joined(chunks)).isEqualTo(text);
        assertThat(chunks).allSatisfy(ChunkerTest::holdsPromises);
    }

    @Property
    void should_keepEveryCharacter_when_chunkIsHalved(@ForAll("texts") final String text) {
        assertThat(Chunker.split(text)).filteredOn(Chunk::canHalve).allSatisfy(chunk -> {
            final var halves = chunk.halves();
            assertThat(halves).hasSize(2).allSatisfy(ChunkerTest::holdsPromises);
            assertThat(joined(halves)).isEqualTo(chunk.text());
        });
    }

    @Provide
    Arbitrary<String> texts() {
        return Arbitraries.frequencyOf(
                Tuple.of(8, Arbitraries.strings().alpha().ofMinLength(1).ofMaxLength(300)),
                Tuple.of(4, Arbitraries.of("\n", "\n\n", ". ", "! ", "? ", " ")),
                Tuple.of(3, Arbitraries.of("😀", "é", "漢", "😀😀😀")))
                .list().ofMinSize(1).ofMaxSize(60).map(parts -> String.join("", parts));
    }

    private static void holdsPromises(final Chunk chunk) {
        final var text = chunk.text();
        assertThat(text.length()).isBetween(1, Chunk.MAX_LENGTH);
        assertThat(Character.isLowSurrogate(text.charAt(0))).isFalse();
        assertThat(Character.isHighSurrogate(text.charAt(text.length() - 1))).isFalse();
    }

    private static String joined(final List<Chunk> chunks) {
        return chunks.stream().map(Chunk::text).collect(Collectors.joining());
    }

    private static List<String> texts(final String text) {
        return Chunker.split(text).stream().map(Chunk::text).toList();
    }
}
