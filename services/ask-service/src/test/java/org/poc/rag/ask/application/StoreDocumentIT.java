package org.poc.rag.ask.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT;

import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import org.poc.rag.ask.ApiClient;
import org.poc.rag.ask.StubEmbedder;
import org.poc.rag.ask.StubEmbedderConfiguration;
import org.poc.rag.ask.TestcontainersConfiguration;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;

@SpringBootTest(webEnvironment = RANDOM_PORT, properties = {"spring.datasource.hikari.maximum-pool-size=1",
        "spring.datasource.hikari.connection-timeout=1000"})
@Import({TestcontainersConfiguration.class, StubEmbedderConfiguration.class})
class StoreDocumentIT {

    @LocalServerPort
    private int port;
    @Autowired
    private StubEmbedder embedder;

    @Test
    void should_holdNoConnection_when_embedding() {
        final var api = new ApiClient(port);
        embedder.answerAfter(Duration.ofSeconds(4));
        final var put = CompletableFuture.supplyAsync(() -> api.put("slow", "Title", "text"));
        await().atMost(Duration.ofSeconds(3)).until(() -> !embedder.batches().isEmpty());

        assertThat(api.get("/api/documents/other").getStatusCode().value()).isEqualTo(404);
        assertThat(put).isNotDone();
        assertThat(put.join().getStatusCode().value()).isEqualTo(200);
    }
}
