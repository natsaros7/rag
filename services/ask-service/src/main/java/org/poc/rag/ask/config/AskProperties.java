package org.poc.rag.ask.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * @param relevanceFloor cosine similarity the best passage needs, or the model is not asked
 * @param contextChars   how much passage text goes into the prompt
 * @param queue          how many questions may wait for the model
 * @param heartbeat      between two signs of life before the first word; only a write shows that the client left
 */
@ConfigurationProperties("ask")
public record AskProperties(
        @DefaultValue("0.6") double relevanceFloor,
        @DefaultValue("2400") int contextChars,
        @DefaultValue("3") int queue,
        @DefaultValue("5s") Duration heartbeat) {

    public AskProperties {
        if (!(relevanceFloor >= -1 && relevanceFloor <= 1)) {
            throw new IllegalArgumentException("ask.relevance-floor must be -1 to 1");
        }
        if (contextChars < 1 || queue < 0 || !heartbeat.isPositive()) {
            throw new IllegalArgumentException("ask.context-chars and ask.heartbeat must be positive, ask.queue not negative");
        }
    }
}
