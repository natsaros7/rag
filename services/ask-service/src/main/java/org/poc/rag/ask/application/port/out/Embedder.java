package org.poc.rag.ask.application.port.out;

import java.time.Duration;
import java.util.List;

public interface Embedder {

    /**
     * One vector per text, in the same order.
     *
     * @param timeout for the whole call
     * @throws TextTooLongException when at least one text is over the model's limit; it does not say which
     * @throws EmbedderUnavailableException when there is no usable answer in time
     */
    List<float[]> embed(List<String> texts, Duration timeout);
}
