package org.poc.rag.ask.application;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.util.List;
import org.poc.rag.ask.application.port.out.Embedder;
import org.poc.rag.ask.application.port.out.PassageIndex;
import org.poc.rag.ask.config.EmbedderProperties;
import org.poc.rag.ask.domain.Passage;
import org.poc.rag.ask.domain.Question;
import org.springframework.stereotype.Service;

@Service
public class SearchPassages {

    private final Embedder embedder;
    private final PassageIndex index;
    private final EmbedderProperties limits;
    private final Timer embedTimer;
    private final Timer dbTimer;

    public SearchPassages(final Embedder embedder, final PassageIndex index, final EmbedderProperties limits,
            final MeterRegistry metrics) {
        this.embedder = embedder;
        this.index = index;
        this.limits = limits;
        embedTimer = metrics.timer("rag.embed", "operation", "search");
        dbTimer = metrics.timer("rag.db", "operation", "search");
    }

    public List<Passage> search(final Question question, final int limit) {
        final var vector = embedTimer.record(
                () -> embedder.embed(List.of(question.text()), limits.questionTimeout()).getFirst());
        return dbTimer.record(() -> index.search(vector, limit));
    }
}
