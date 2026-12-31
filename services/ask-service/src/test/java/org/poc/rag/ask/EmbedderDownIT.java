package org.poc.rag.ask;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT;

import java.time.Duration;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

class EmbedderDownIT {

    private static final String QUESTION_TIMEOUT = "embedder.question-timeout=400ms";
    private static final String BATCH_TIMEOUT = "embedder.batch-timeout=400ms";
    private static final String STORE_TIMEOUT = "embedder.store-timeout=900ms";

    @Nested
    @SpringBootTest(webEnvironment = RANDOM_PORT, properties = {QUESTION_TIMEOUT, BATCH_TIMEOUT, STORE_TIMEOUT})
    @Import({TestcontainersConfiguration.class, StubEmbedderConfiguration.class})
    class Slow {

        @LocalServerPort
        private int port;
        @Autowired
        private StubEmbedder embedder;
        private ApiClient api;

        @BeforeEach
        void store() {
            api = new ApiClient(port);
            embedder.reset();
            api.delete("kept");
            assertThat(api.put("kept", "Title", "first text").getStatusCode().value()).isEqualTo(200);
        }

        @Test
        void should_answer503AndKeepVersion_when_embedderHangs() {
            embedder.answerAfter(Duration.ofSeconds(20));
            assertUnavailable(() -> api.search("any question"), Duration.ofSeconds(3));
            assertUnavailable(() -> api.put("kept", "Title", "second text"), Duration.ofSeconds(3));
            assertOthersWork(api);
        }

        @Test
        void should_answer503AndKeepVersion_when_batchesAreSlowTogether() {
            embedder.answerAfter(Duration.ofMillis(250));
            assertUnavailable(() -> api.put("kept", "Title", "a".repeat(1200 * 16 * 8)), Duration.ofSeconds(3));
            assertThat(embedder.batches()).hasSizeBetween(3, 6); // the first is the one that stored it
            assertOthersWork(api);
        }
    }

    @Nested
    @SpringBootTest(webEnvironment = RANDOM_PORT, properties = "embedder.base-url=http://127.0.0.1:1")
    @Import(TestcontainersConfiguration.class)
    class Refused {

        @Test
        void should_answer503_when_connectionIsRefused(@LocalServerPort final int port) {
            assertUnavailable(() -> new ApiClient(port).search("any question"), Duration.ofSeconds(6));
            assertUnavailable(() -> new ApiClient(port).put("new", "Title", "text"), Duration.ofSeconds(6));
            assertThat(new ApiClient(port).get("/api/documents/new").getStatusCode().value()).isEqualTo(404);
        }
    }

    @Nested
    @SpringBootTest(webEnvironment = RANDOM_PORT, properties = "embedder.base-url=http://embedder.invalid:8080")
    @Import(TestcontainersConfiguration.class)
    class UnknownHost {

        @Test
        void should_answer503_when_hostIsUnknown(@LocalServerPort final int port) {
            assertUnavailable(() -> new ApiClient(port).search("any question"), Duration.ofSeconds(6));
        }
    }

    private static void assertUnavailable(final Supplier<ResponseEntity<String>> call, final Duration within) {
        final var start = System.nanoTime();
        final var response = call.get();
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(within);
        assertThat(response.getStatusCode().value()).isEqualTo(503);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
    }

    private static void assertOthersWork(final ApiClient api) {
        assertThat(api.get("/api/documents/kept").getBody()).contains("\"version\":1").contains("\"chunks\":1");
        assertThat(api.get("/actuator/health/readiness").getStatusCode().value()).isEqualTo(200);
        assertThat(api.delete("kept").getStatusCode().value()).isEqualTo(204);
    }
}
