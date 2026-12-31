package org.poc.rag.ask;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;

@SpringBootTest(webEnvironment = RANDOM_PORT)
@Import({TestcontainersConfiguration.class, StubEmbedderConfiguration.class})
@ExtendWith(OutputCaptureExtension.class)
class LogContentIT {

    private static final String MARKER = "xylophone";

    @LocalServerPort
    private int port;
    @Autowired
    private StubEmbedder embedder;

    @Test
    void should_logNoContent_when_requestsSucceedOrFail(final CapturedOutput output) {
        final var api = new ApiClient(port);
        embedder.reset();
        api.put("log", MARKER, MARKER);
        api.search(MARKER);
        api.put("log", MARKER, MARKER + "\u0000");
        api.put("bad id " + MARKER, MARKER, MARKER);
        api.search(MARKER + "\u0000");
        api.search(MARKER.repeat(200));
        embedder.answerWith(500, "{\"error\":{\"message\":\"" + MARKER + "\"}}");
        assertThat(api.search(MARKER).getStatusCode().value()).isEqualTo(503);
        api.put("log", MARKER, MARKER);
        embedder.refuseTextsOver(1);
        embedder.answerWith(400, "{\"error\":{\"message\":\"too large to process " + MARKER + "\"}}");
        assertThat(api.put("log", MARKER, MARKER).getStatusCode().value()).isEqualTo(422);
        embedder.reset();

        assertThat(output.getAll()).contains("the embedder did not answer").doesNotContain(MARKER);
    }
}
