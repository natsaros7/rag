package org.poc.rag.ask;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT;

import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.poc.rag.ask.StubModel.Behaviour;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;

@SpringBootTest(webEnvironment = RANDOM_PORT)
@Import({TestcontainersConfiguration.class, StubEmbedderConfiguration.class, StubModelConfiguration.class})
@ExtendWith(OutputCaptureExtension.class)
class LogContentIT {

    private static final String MARKER = "xylophone";

    @LocalServerPort
    private int port;
    @Autowired
    private StubEmbedder embedder;
    @Autowired
    private StubModel model;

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

        api.put("log", MARKER, MARKER);
        model.answer(Duration.ZERO, MARKER, " [1]");
        assertThat(api.ask(MARKER)).contains("event:done").contains("\"grounded\":true");
        for (final var behaviour : List.of(Behaviour.REFUSE, Behaviour.BREAK_OFF, Behaviour.REPORT_ERROR)) {
            model.behave(behaviour);
            assertThat(api.ask(MARKER)).doesNotContain("event:done");
        }
        model.reset();

        assertThat(output.getAll()).contains("the embedder did not answer").contains("an answer failed").doesNotContain(MARKER);
    }
}
