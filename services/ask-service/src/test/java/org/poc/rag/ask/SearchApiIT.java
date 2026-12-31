package org.poc.rag.ask;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;

@SpringBootTest(webEnvironment = RANDOM_PORT)
@Import({TestcontainersConfiguration.class, StubEmbedderConfiguration.class})
class SearchApiIT {

    @LocalServerPort
    private int port;
    @Autowired
    private StubEmbedder embedder;
    private ApiClient api;

    @BeforeEach
    void connect() {
        api = new ApiClient(port);
        embedder.reset();
    }

    @Test
    void should_putBestFirst_when_searching() {
        api.put("lunch", "Canteen", "The canteen serves lunch at noon.");
        api.put("badge", "Badges", "A lost badge is blocked by reception.");
        final var found = api.search("who blocked my lost badge");
        assertThat(found.getStatusCode().value()).isEqualTo(200);
        assertThat(found.getBody()).startsWith("{\"passages\":[{\"documentId\":\"badge\"").contains("\"similarity\":0.");
    }

    @Test
    void should_answer400_when_embedderRefusesQuestion() {
        embedder.refuseTextsOver(500);
        final var refused = api.search("?".repeat(600));
        assertThat(refused.getStatusCode().value()).isEqualTo(400);
        assertThat(refused.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
    }
}
