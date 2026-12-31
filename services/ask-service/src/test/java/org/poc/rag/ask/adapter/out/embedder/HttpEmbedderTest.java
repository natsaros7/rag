package org.poc.rag.ask.adapter.out.embedder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.poc.rag.ask.StubEmbedder;
import org.poc.rag.ask.application.port.out.EmbedderUnavailableException;
import org.poc.rag.ask.application.port.out.TextTooLongException;
import org.poc.rag.ask.config.EmbedderProperties;

@Timeout(20)
class HttpEmbedderTest {

    private static final Duration ENOUGH = Duration.ofSeconds(10);
    private static final Duration SHORT = Duration.ofMillis(300);

    private final StubEmbedder server = new StubEmbedder();
    private final HttpEmbedder embedder = embedderAt(server.baseUrl());

    @AfterEach
    void stop() {
        server.close();
    }

    @Test
    void should_returnVectorsInOrder_when_serverAnswersOutOfOrder() {
        final var texts = List.of("red apple", "blue sea", "green tree");
        assertThat(embedder.embed(texts, ENOUGH)).containsExactly(
                StubEmbedder.vector("red apple"), StubEmbedder.vector("blue sea"), StubEmbedder.vector("green tree"));
        assertThat(server.batches()).containsExactly(texts);
    }

    @Test
    void should_sayTextTooLong_when_serverRefusesForLength() {
        server.refuseTextsOver(5);
        assertThatThrownBy(() -> embedder.embed(List.of("short", "longer"), ENOUGH))
                .isInstanceOf(TextTooLongException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"error\":{\"code\":400,\"message\":\"input is invalid\"}}", "not json", "", "{}", "[]", "{\"error\":null}"})
    void should_beUnavailable_when_badRequestHasAnotherReason(final String body) {
        server.answerWith(400, body);
        assertUnavailable(embedder);
    }

    @ParameterizedTest
    @ValueSource(ints = {401, 404, 500, 503})
    void should_beUnavailable_when_serverFails(final int status) {
        server.answerWith(status, "{\"error\":{\"message\":\"too large to process\"}}");
        assertUnavailable(embedder);
    }

    @ParameterizedTest
    @ValueSource(strings = {"not json", "", "{}", "{\"data\":[]}", "{\"data\":[null]}",
            "{\"data\":[{\"index\":0,\"embedding\":[1.0]}]}", "{\"data\":[{\"index\":0}]}"})
    void should_beUnavailable_when_answerIsNotOneVectorPerText(final String body) {
        server.answerWith(200, body);
        assertUnavailable(embedder);
    }

    @Test
    void should_beUnavailable_when_positionIsRepeated() {
        final var vector = "[" + "0.5,".repeat(383) + "0.5]";
        final var item = "{\"index\":0,\"embedding\":" + vector + "}";
        server.answerWith(200, "{\"data\":[" + item + "," + item + "]}");
        assertThatThrownBy(() -> embedder.embed(List.of("a", "b"), ENOUGH))
                .isInstanceOf(EmbedderUnavailableException.class);
    }

    @Test
    void should_beUnavailableInTime_when_serverHangs() {
        server.answerAfter(ENOUGH);
        final var start = System.nanoTime();
        assertThatThrownBy(() -> embedder.embed(List.of("a"), SHORT)).isInstanceOf(EmbedderUnavailableException.class);
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(3));
    }

    @Test
    void should_beUnavailableInTime_when_bodyNeverArrives() {
        server.stallAfterHeaders();
        final var start = System.nanoTime();
        assertThatThrownBy(() -> embedder.embed(List.of("a"), SHORT)).isInstanceOf(EmbedderUnavailableException.class);
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(3));
    }

    @Test
    void should_beUnavailable_when_connectionIsRefused() {
        server.close();
        assertUnavailable(embedder);
    }

    @Test
    void should_beUnavailable_when_hostIsUnknown() {
        assertUnavailable(embedderAt("http://embedder.invalid:8080"));
    }

    private static void assertUnavailable(final HttpEmbedder embedder) {
        assertThatThrownBy(() -> embedder.embed(List.of("a secret"), ENOUGH))
                .isInstanceOf(EmbedderUnavailableException.class).hasMessageNotContaining("secret");
    }

    private static HttpEmbedder embedderAt(final String baseUrl) {
        return new HttpEmbedder(new EmbedderProperties(baseUrl, Duration.ofSeconds(1), ENOUGH, ENOUGH, ENOUGH));
    }
}
