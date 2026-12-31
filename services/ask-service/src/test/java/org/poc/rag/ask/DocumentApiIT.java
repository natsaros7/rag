package org.poc.rag.ask;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.poc.rag.ask.application.port.out.PassageIndex;
import org.poc.rag.ask.domain.Passage;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;

@SpringBootTest(webEnvironment = RANDOM_PORT)
@Import({TestcontainersConfiguration.class, StubEmbedderConfiguration.class})
class DocumentApiIT {

    @LocalServerPort
    private int port;
    @Autowired
    private PassageIndex index;
    @Autowired
    private StubEmbedder embedder;
    private ApiClient api;

    @BeforeEach
    void connect() {
        api = new ApiClient(port);
        embedder.reset();
    }

    @Test
    void should_findPassage_when_documentWasPut() {
        final var put = api.put("vpn", "Remote access", "Reset the tunnel certificate every spring.");
        assertThat(put.getStatusCode().value()).isEqualTo(200);
        assertThat(put.getBody()).contains("\"id\":\"vpn\"").contains("\"version\":1");
        assertThat(index.search(StubEmbedder.vector("tunnel certificate"), 1)).extracting(Passage::documentId)
                .containsExactly("vpn");
        assertThat(api.get("/api/documents/vpn").getBody()).contains("\"chunks\":1").contains("\"source\":\"slack\"");
    }

    @Test
    void should_notFindPassage_when_documentWasDeleted() {
        api.put("gone", "Title", "zebra crossing");
        assertThat(api.delete("gone").getStatusCode().value()).isEqualTo(204);
        assertThat(api.get("/api/documents/gone").getStatusCode().value()).isEqualTo(404);
        assertThat(index.search(StubEmbedder.vector("zebra crossing"), 50)).extracting(Passage::documentId)
                .doesNotContain("gone");
    }

    @Test
    void should_answer204_when_deletingUnknownDocument() {
        assertThat(api.delete("never-stored").getStatusCode().value()).isEqualTo(204);
    }

    @Test
    void should_storeAllText_when_embedderRefusesAPart() {
        embedder.refuseTextsOver(700);
        assertThat(api.put("long", "Title", "a".repeat(1200)).getStatusCode().value()).isEqualTo(200);
        assertThat(api.get("/api/documents/long").getBody()).contains("\"chunks\":2");
    }
}
