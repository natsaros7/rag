package org.poc.rag.ask;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.micrometer.metrics.test.autoconfigure.AutoConfigureMetrics;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.RestClient;

@SpringBootTest(webEnvironment = RANDOM_PORT)
@AutoConfigureMetrics // Boot disables metrics export in tests by default
@Import({TestcontainersConfiguration.class, StubEmbedderConfiguration.class, StubModelConfiguration.class})
class MetricsIT {

    @LocalServerPort
    private int port;

    @Test
    void should_exposePrometheusMetrics_when_scraped() {
        final var client = RestClient.create("http://localhost:" + port);
        client.get().uri("/actuator/health").retrieve().toBodilessEntity();

        final var response = client.get().uri("/actuator/prometheus").retrieve().toEntity(String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody())
                .contains("http_server_requests_seconds_bucket")
                .contains("hikaricp_connections_pending")
                .contains("tomcat_threads_busy_threads")
                .contains("application=\"ask-service\"");
    }

    @Test
    void should_timeEmbeddingAndDatabase_when_storingAndSearching() {
        final var api = new ApiClient(port);
        api.put("metrics", "Title", "text");
        api.search("any question");

        final var body = api.get("/actuator/prometheus").getBody();

        for (final var operation : List.of("store", "search")) {
            assertThat(body).containsPattern("rag_embed_seconds_count\\{[^}]*operation=\"" + operation + "\"[^}]*} [1-9]")
                    .containsPattern("rag_db_seconds_count\\{[^}]*operation=\"" + operation + "\"[^}]*} [1-9]");
        }
    }

    @Test
    void should_measureWaitsApart_when_asking() {
        final var api = new ApiClient(port);
        api.put("metrics", "Title", "any question");
        assertThat(api.ask("any question")).contains("event:done");

        final var body = api.get("/actuator/prometheus").getBody();

        for (final var timer : List.of("queue", "first_word", "answer")) {
            assertThat(body).contains("rag_ask_" + timer + "_seconds_bucket");
        }
        assertThat(body).contains("rag_ask_passages_count").contains("rag_ask_tokens_per_second_count")
                .containsPattern("rag_ask_questions_total\\{[^}]*outcome=\"answered\"[^}]*} [1-9]");
    }
}
