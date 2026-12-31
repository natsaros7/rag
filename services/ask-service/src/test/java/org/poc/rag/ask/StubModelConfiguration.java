package org.poc.rag.ask;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;

@TestConfiguration(proxyBeanMethods = false)
public class StubModelConfiguration {

    @Bean
    StubModel stubModel() {
        return new StubModel();
    }

    @Bean
    DynamicPropertyRegistrar stubModelUrl(final StubModel stub) {
        return registry -> registry.add("model.base-url", stub::baseUrl);
    }
}
