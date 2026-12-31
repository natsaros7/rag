package org.poc.rag.ask.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.poc.rag.ask.application.port.out.EmbeddedChunk;
import org.poc.rag.ask.application.port.out.Embedder;
import org.poc.rag.ask.application.port.out.EmbedderUnavailableException;
import org.poc.rag.ask.application.port.out.PassageIndex;
import org.poc.rag.ask.application.port.out.StoredDocument;
import org.poc.rag.ask.application.port.out.TextTooLongException;
import org.poc.rag.ask.config.EmbedderProperties;
import org.poc.rag.ask.domain.Document;
import org.poc.rag.ask.domain.DocumentId;
import org.poc.rag.ask.domain.Passage;

class StoreDocumentTest {

    private final FakeEmbedder embedder = new FakeEmbedder();
    private final FakeIndex index = new FakeIndex();
    private final SimpleMeterRegistry metrics = new SimpleMeterRegistry();

    @Test
    void should_embedInBatchesOf16_when_documentIsLong() {
        final var text = "a".repeat(1200 * 40);
        assertThat(store(text, Duration.ofSeconds(50))).isEqualTo(7);
        assertThat(embedder.calls).extracting(List::size).containsExactly(16, 16, 8);
        assertThat(index.text()).isEqualTo(text);
        assertThat(embedder.calls.getFirst().getFirst()).isEqualTo("Title\n" + "a".repeat(1200));
    }

    @Test
    void should_keepVectorWithItsChunk_when_stored() {
        store("a".repeat(1200) + "b".repeat(300), Duration.ofSeconds(50));
        assertThat(index.stored).allSatisfy(c ->
                assertThat(c.vector()).containsExactly(("Title\n" + c.chunk().text()).hashCode()));
    }

    @Test
    void should_splitOnlyLongChunk_when_batchIsRefused() {
        final var text = "a".repeat(1200) + "#".repeat(1200) + "b".repeat(1200);
        embedder.refuses = input -> input.contains("#".repeat(700));
        store(text, Duration.ofSeconds(50));
        assertThat(index.stored).extracting(c -> c.chunk().text().length()).containsExactly(1200, 600, 600, 1200);
        assertThat(index.text()).isEqualTo(text);
        assertThat(metrics.counter("rag.chunks.halved").count()).isEqualTo(1);
    }

    @Test
    void should_answer422_when_smallestPieceIsRefused() {
        embedder.refuses = input -> input.contains("#");
        assertThatThrownBy(() -> store("a".repeat(1200) + "#".repeat(1200), Duration.ofSeconds(50)))
                .isInstanceOf(TextNotEmbeddableException.class);
        assertThat(index.stored).isNull();
    }

    @Test
    void should_stopAndStoreNothing_when_timeIsUp() {
        embedder.takes = Duration.ofMillis(60);
        assertThatThrownBy(() -> store("a".repeat(1200 * 160), Duration.ofMillis(150)))
                .isInstanceOf(EmbedderUnavailableException.class);
        assertThat(embedder.calls).hasSizeLessThan(5);
        assertThat(index.stored).isNull();
    }

    @Test
    void should_giveNoCallMoreThanTheTimeLeft_when_embedding() {
        embedder.takes = Duration.ofMillis(20);
        store("a".repeat(1200 * 40), Duration.ofSeconds(5));
        assertThat(embedder.timeouts).allSatisfy(t -> assertThat(t).isLessThanOrEqualTo(Duration.ofSeconds(5)))
                .isSortedAccordingTo((a, b) -> b.compareTo(a));
    }

    @Test
    void should_capCallAtBatchTimeout_when_muchTimeIsLeft() {
        store("a", Duration.ofSeconds(50));
        assertThat(embedder.timeouts).containsExactly(Duration.ofSeconds(30));
    }

    private long store(final String text, final Duration storeTimeout) {
        final var limits = new EmbedderProperties("http://unused", Duration.ofSeconds(1), Duration.ofSeconds(5),
                Duration.ofSeconds(30), storeTimeout);
        return new StoreDocument(embedder, index, limits, metrics)
                .store(new Document(new DocumentId("doc-1"), "Title", text, "slack"));
    }

    private static final class FakeEmbedder implements Embedder {

        private final List<List<String>> calls = new ArrayList<>();
        private final List<Duration> timeouts = new ArrayList<>();
        private Predicate<String> refuses = input -> false;
        private Duration takes = Duration.ZERO;

        @Override
        public List<float[]> embed(final List<String> texts, final Duration timeout) {
            calls.add(texts);
            timeouts.add(timeout);
            try {
                Thread.sleep(takes);
            } catch (final InterruptedException e) {
                throw new IllegalStateException(e);
            }
            if (texts.stream().anyMatch(refuses)) {
                throw new TextTooLongException();
            }
            return texts.stream().map(t -> new float[] {t.hashCode()}).toList();
        }
    }

    private static final class FakeIndex implements PassageIndex {

        private List<EmbeddedChunk> stored;

        private String text() {
            return stored.stream().map(c -> c.chunk().text()).collect(Collectors.joining());
        }

        @Override
        public long replace(final Document document, final List<EmbeddedChunk> chunks) {
            stored = chunks;
            return 7;
        }

        @Override
        public Optional<StoredDocument> find(final DocumentId id) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void remove(final DocumentId id) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<Passage> search(final float[] question, final int limit) {
            throw new UnsupportedOperationException();
        }
    }
}
