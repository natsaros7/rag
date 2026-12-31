package org.poc.rag.ask.application;

import java.time.Duration;
import java.util.List;
import org.poc.rag.ask.domain.Passage;

/**
 * Gets one {@code sources}, any number of {@code token}, then one {@code done}; or {@code failed} at any point as the last call.
 * Each throws {@link ListenerGoneException} when nobody listens any more.
 */
public interface AnswerListener {

    void sources(List<Passage> passages);

    void token(String text);

    void done(Outcome outcome);

    void failed();

    /**
     * @param citations numbers of the passages the answer names, from 1
     * @param answered  false when the documents do not hold the answer
     * @param grounded  whether the answer names at least one passage that was sent
     */
    record Outcome(List<Integer> citations, boolean answered, boolean grounded, Duration queued, Duration firstWord, Duration total) {
    }
}
