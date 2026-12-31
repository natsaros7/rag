package org.poc.rag.ask.config;

import java.time.Duration;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * @param storeTimeout for all batches of one document together; below the edge's 60 s, so the client gets our answer
 */
@ConfigurationProperties("embedder")
public record EmbedderProperties(
        String baseUrl,
        @DefaultValue("1s") Duration connectTimeout,
        @DefaultValue("5s") Duration questionTimeout,
        @DefaultValue("30s") Duration batchTimeout,
        @DefaultValue("50s") Duration storeTimeout) {

    public EmbedderProperties {
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new IllegalArgumentException("embedder.base-url must be set");
        }
        Map.of("connect-timeout", connectTimeout, "question-timeout", questionTimeout,
                "batch-timeout", batchTimeout, "store-timeout", storeTimeout).forEach((name, value) -> {
                    if (!value.isPositive()) {
                        throw new IllegalArgumentException("embedder." + name + " must be positive");
                    }
                });
    }
}
