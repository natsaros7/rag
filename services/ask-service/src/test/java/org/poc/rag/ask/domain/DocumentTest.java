package org.poc.rag.ask.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class DocumentTest {

    private static final DocumentId ID = new DocumentId("doc-1");
    private static final int MAX_BYTES = 200 * 1024;

    @ParameterizedTest
    @ValueSource(strings = {"a", "A_b-9"})
    void should_accept_when_idIsPlain(final String id) {
        assertThat(new DocumentId(id).value()).isEqualTo(id);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "a b", "a/b", "é", "a\n", "../a"})
    void should_refuse_when_idHasOtherCharacters(final String id) {
        assertThatThrownBy(() -> new DocumentId(id)).isInstanceOf(InvalidInputException.class);
    }

    @Test
    void should_refuse_when_idIsOver100() {
        assertThat(new DocumentId("a".repeat(100)).value()).hasSize(100);
        assertThatThrownBy(() -> new DocumentId("a".repeat(101))).isInstanceOf(InvalidInputException.class);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" \n", "a\u0000b", "a\ud800b", "\udc00"})
    void should_refuse_when_anyTextIsBlankOrCannotBeStored(final String bad) {
        assertThatThrownBy(() -> new Document(ID, bad, "text", "slack")).isInstanceOf(InvalidInputException.class);
        assertThatThrownBy(() -> new Document(ID, "title", bad, "slack")).isInstanceOf(InvalidInputException.class);
        assertThatThrownBy(() -> new Document(ID, "title", "text", bad)).isInstanceOf(InvalidInputException.class);
    }

    @Test
    void should_refuse_when_titleOrSourceIsTooLong() {
        assertThat(new Document(ID, "t".repeat(10_000), "text", "s".repeat(100)).title()).hasSize(10_000);
        assertThatThrownBy(() -> new Document(ID, "t".repeat(10_001), "text", "slack"))
                .isInstanceOf(InvalidInputException.class);
        assertThatThrownBy(() -> new Document(ID, "title", "text", "s".repeat(101)))
                .isInstanceOf(InvalidInputException.class);
    }

    @Test
    void should_countBytesNotCharacters_when_textIsLarge() {
        assertThat(new Document(ID, "title", "é".repeat(MAX_BYTES / 2), "slack").text()).hasSize(MAX_BYTES / 2);
        assertThatThrownBy(() -> new Document(ID, "title", "é".repeat(MAX_BYTES / 2) + "a", "slack"))
                .isInstanceOf(DocumentTooLargeException.class);
    }

    @Test
    void should_notRepeatContent_when_inputIsRefused() {
        assertThatThrownBy(() -> new Document(ID, "secret\u0000", "text", "slack"))
                .hasMessageContaining("title").hasMessageNotContaining("secret");
        assertThatThrownBy(() -> new DocumentId("secret id")).hasMessageNotContaining("secret");
    }

    @Test
    void should_putCappedTitleInFront_when_chunkIsEmbedded() {
        final var chunk = new Chunk("body");
        assertThat(new Document(ID, "Title", "body", "slack").embeddingInput(chunk)).isEqualTo("Title\nbody");
        assertThat(new Document(ID, "t".repeat(121), "body", "slack").embeddingInput(chunk))
                .isEqualTo("t".repeat(120) + "\nbody");
        assertThat(new Document(ID, "t".repeat(119) + "😀", "body", "slack").embeddingInput(chunk))
                .isEqualTo("t".repeat(119) + "\nbody");
    }
}
