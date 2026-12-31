package org.poc.rag.ask.application;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.time.Duration;
import java.util.List;
import java.util.function.Supplier;
import java.util.stream.Gatherers;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.poc.rag.ask.application.port.out.EmbeddedChunk;
import org.poc.rag.ask.application.port.out.Embedder;
import org.poc.rag.ask.application.port.out.EmbedderUnavailableException;
import org.poc.rag.ask.application.port.out.PassageIndex;
import org.poc.rag.ask.application.port.out.TextTooLongException;
import org.poc.rag.ask.config.EmbedderProperties;
import org.poc.rag.ask.domain.Chunk;
import org.poc.rag.ask.domain.Chunker;
import org.poc.rag.ask.domain.Document;
import org.springframework.stereotype.Service;

/** Not transactional on purpose: embedding takes seconds, and no database connection may wait for it. */
@Service
public class StoreDocument {

    private static final int BATCH = 16;

    private final Embedder embedder;
    private final PassageIndex index;
    private final EmbedderProperties limits;
    private final Timer embedTimer;
    private final Timer dbTimer;
    private final Counter halved;

    public StoreDocument(final Embedder embedder, final PassageIndex index, final EmbedderProperties limits,
            final MeterRegistry metrics) {
        this.embedder = embedder;
        this.index = index;
        this.limits = limits;
        embedTimer = metrics.timer("rag.embed", "operation", "store");
        dbTimer = metrics.timer("rag.db", "operation", "store");
        halved = metrics.counter("rag.chunks.halved");
    }

    /** @return the new version */
    public long store(final Document document) {
        final var end = System.nanoTime() + limits.storeTimeout().toNanos();
        final Supplier<Duration> timeLeft = () -> Duration.ofNanos(end - System.nanoTime());
        final var chunks = embedTimer.record(() -> Chunker.split(document.text()).stream()
                .gather(Gatherers.windowFixed(BATCH))
                .flatMap(batch -> embed(document, batch, timeLeft))
                .toList());
        return dbTimer.record(() -> index.replace(document, chunks));
    }

    private Stream<EmbeddedChunk> embed(final Document document, final List<Chunk> batch, final Supplier<Duration> timeLeft) {
        final var left = timeLeft.get();
        if (!left.isPositive()) {
            throw new EmbedderUnavailableException("embedding the document took too long");
        }
        final var timeout = left.compareTo(limits.batchTimeout()) < 0 ? left : limits.batchTimeout();
        try {
            final var vectors = embedder.embed(batch.stream().map(document::embeddingInput).toList(), timeout);
            return IntStream.range(0, batch.size()).mapToObj(i -> new EmbeddedChunk(batch.get(i), vectors.get(i)));
        } catch (final TextTooLongException e) {
            return smaller(batch).stream().flatMap(part -> embed(document, List.of(part), timeLeft));
        }
    }

    /** The embedder does not say which text was too long, so a batch is taken apart before anything is halved. */
    private List<Chunk> smaller(final List<Chunk> refused) {
        if (refused.size() > 1) {
            return refused;
        }
        final var chunk = refused.getFirst();
        if (!chunk.canHalve()) {
            throw new TextNotEmbeddableException();
        }
        halved.increment();
        return chunk.halves();
    }
}
