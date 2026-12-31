package org.poc.rag.ask.config;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import org.junit.jupiter.api.Test;

class EmbedderPropertiesTest {

    private static final Duration OK = Duration.ofSeconds(1);

    @Test
    void should_nameTheSetting_when_itIsWrong() {
        assertThatThrownBy(() -> new EmbedderProperties(" ", OK, OK, OK, OK)).hasMessageContaining("base-url");
        assertThatThrownBy(() -> new EmbedderProperties(null, OK, OK, OK, OK)).hasMessageContaining("base-url");
        assertThatThrownBy(() -> new EmbedderProperties("http://e", OK, OK, OK, Duration.ZERO))
                .hasMessageContaining("store-timeout");
        assertThatThrownBy(() -> new EmbedderProperties("http://e", OK, Duration.ofSeconds(-1), OK, OK))
                .hasMessageContaining("question-timeout");
    }
}
