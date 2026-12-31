package org.poc.rag.ask.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** @param silenceTimeout the longest wait for the next byte, not for the whole answer; below the edge's 75 s */
@ConfigurationProperties("model")
public record ModelProperties(
        String baseUrl,
        @DefaultValue("1s") Duration connectTimeout,
        @DefaultValue("60s") Duration silenceTimeout) {

    public ModelProperties {
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new IllegalArgumentException("model.base-url must be set");
        }
        if (!connectTimeout.isPositive() || !silenceTimeout.isPositive()) {
            throw new IllegalArgumentException("model timeouts must be positive");
        }
    }
}
