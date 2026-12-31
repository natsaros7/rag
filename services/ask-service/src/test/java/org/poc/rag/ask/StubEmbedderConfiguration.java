package org.poc.rag.ask;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;

/** One stub for all ITs that share a context; each test resets it. */
@TestConfiguration(proxyBeanMethods = false)
public class StubEmbedderConfiguration {

    @Bean
    StubEmbedder stubEmbedder() {
        return new StubEmbedder();
    }

    @Bean
    DynamicPropertyRegistrar stubEmbedderUrl(final StubEmbedder stub) {
        return registry -> registry.add("embedder.base-url", stub::baseUrl);
    }
}
