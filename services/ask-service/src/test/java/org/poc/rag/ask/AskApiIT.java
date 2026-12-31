package org.poc.rag.ask;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.when;
import static org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT;

import io.micrometer.core.instrument.MeterRegistry;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.poc.rag.ask.StubModel.Behaviour;
import org.poc.rag.ask.application.AskQuestion;
import org.poc.rag.ask.application.SearchPassages;
import org.poc.rag.ask.application.StoreDocument;
import org.poc.rag.ask.application.port.out.PassageIndex;
import org.poc.rag.ask.application.port.out.TextTooLongException;
import org.poc.rag.ask.config.AskProperties;
import org.poc.rag.ask.config.ModelProperties;
import org.poc.rag.ask.domain.Passage;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/** A real server and a stub model. The search is replaced, so this one needs no database. */
@SpringBootTest(webEnvironment = RANDOM_PORT, classes = AskApiIT.WithoutDatabase.class, properties = {
        "ask.heartbeat=100ms", "model.silence-timeout=1500ms",
        "spring.mvc.async.request-timeout=500ms", // a stream without its own limit would be cut here
        "spring.autoconfigure.exclude=org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration,"
                + "org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration",
        "management.endpoint.health.group.readiness.include=readinessState"})
class AskApiIT {

    private static final StubModel MODEL = new StubModel();
    private static final Duration SOON = Duration.ofSeconds(5);

    @LocalServerPort
    private int port;
    @Autowired
    private MeterRegistry metrics;
    @MockitoBean
    private SearchPassages searchPassages;
    @MockitoBean
    private StoreDocument storeDocument;
    @MockitoBean
    private PassageIndex passageIndex;

    private final HttpClient http = HttpClient.newHttpClient();
    private final List<Stream> streams = new ArrayList<>();

    @DynamicPropertySource
    static void model(final DynamicPropertyRegistry registry) {
        registry.add("model.base-url", MODEL::baseUrl);
    }

    @BeforeEach
    void find() {
        MODEL.reset();
        doReturn(List.of(new Passage("leave", "Leave", "wiki", 0, "Sixteen <b>weeks</b>.", 0.9)))
                .when(searchPassages).search(any(), anyInt());
    }

    /** Every test ends with a free slot, whatever it did. */
    @AfterEach
    void leaveAndCheckSlot() {
        streams.forEach(Stream::close);
        find();
        MODEL.answer(Duration.ZERO, "Fine [1].");
        await().atMost(SOON).until(() -> {
            try (var stream = ask("is the slot free?")) {
                return stream.status() == 200 && stream.rest().getLast().contains("\"answered\":true");
            }
        });
    }

    @Test
    void should_streamSourcesTokensDone_when_passagesFound() {
        final var stream = ask("How long is leave?");
        assertThat(stream.status()).isEqualTo(200);
        assertThat(stream.header("Content-Type")).startsWith("text/event-stream");
        final var events = stream.rest();
        assertThat(events).hasSize(4);
        assertThat(events.get(0)).isEqualTo("sources {\"passages\":[{\"number\":1,\"documentId\":\"leave\",\"title\":\"Leave\","
                + "\"source\":\"wiki\",\"position\":0,\"text\":\"Sixteen <b>weeks</b>.\",\"similarity\":0.9}]}");
        assertThat(events.get(1)).isEqualTo("token {\"text\":\"Sixteen weeks \"}");
        assertThat(events.get(2)).isEqualTo("token {\"text\":\"[1].\"}");
        assertThat(events.get(3)).startsWith("done {\"citations\":[1],\"answered\":true,\"grounded\":true,\"timings\":{\"queueMs\":0,");
    }

    @Test
    void should_sendTokensAsTheyCome_when_answerIsSlow() {
        MODEL.answer(Duration.ofMillis(400), "a", "b", "c", "d");
        final var stream = ask("How long is leave?");
        assertThat(stream.next()).startsWith("sources");
        assertThat(stream.next()).isEqualTo("token {\"text\":\"a\"}");
        final var start = System.nanoTime();
        assertThat(stream.rest()).hasSize(4).last().asString().startsWith("done");
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isGreaterThan(Duration.ofMillis(900));
    }

    @Test
    void should_answer400_when_questionIsInvalid() {
        assertProblem(ask("ab"), 400);
    }

    @Test
    void should_answer400_when_embedderRefusesQuestion() {
        when(searchPassages.search(any(), anyInt())).thenThrow(new TextTooLongException());
        assertProblem(ask("a very long question"), 400);
    }

    @Test
    void should_answer503_when_queueIsFull() {
        MODEL.behave(Behaviour.STALL);
        IntStream.range(0, 4).forEach(i -> assertThat(ask("question " + i).status()).isEqualTo(200));
        final var refused = ask("one too many");
        assertProblem(refused, 503);
        assertThat(refused.header("Retry-After")).isEqualTo("15");
    }

    @Test
    void should_serveInOrder_when_questionsWaitOverSeveralHeartbeats() {
        MODEL.answer(Duration.ofMillis(500), "Fine [1].");
        final var asked = IntStream.range(0, 4).mapToObj(i -> ask("question " + i)).toList();
        final var last = asked.get(3).rest();
        assertThat(asked.get(3).comments).isGreaterThan(5);
        assertThat(last.getLast()).startsWith("done").doesNotContain("\"queueMs\":0,");
        assertThat(MODEL.requests()).hasSize(4);
        IntStream.range(0, 4).forEach(i -> assertThat(MODEL.requests().get(i)).contains("question " + i));
    }

    @Test
    void should_freeSlot_when_clientDisconnectsWhileWaiting() {
        MODEL.answer(Duration.ofMillis(300), "word ".repeat(20).split("(?<= )"));
        final var waiting = IntStream.range(0, 4).mapToObj(i -> ask("question " + i)).toList();
        assertThat(ask("no room").status()).isEqualTo(503);
        waiting.get(2).close();
        await().atMost(SOON).until(() -> ask("room again").status() == 200);
        assertThat(MODEL.requests()).as("the others still wait").hasSize(1);
    }

    @Test
    void should_freeSlot_when_clientDisconnectsWhilePromptIsRead() {
        MODEL.behave(Behaviour.STALL);
        final var stream = ask("How long is leave?");
        assertThat(stream.next()).startsWith("sources");
        stream.close();
        await().atMost(Duration.ofSeconds(1)).until(() -> MODEL.hangUps() == 1); // sooner than the silence limit
    }

    @Test
    void should_freeSlot_when_clientDisconnectsWhileWriting() {
        MODEL.answer(Duration.ofMillis(50), "word ".repeat(200).split("(?<= )"));
        final var stream = ask("How long is leave?");
        stream.next();
        assertThat(stream.next()).startsWith("token");
        final var left = count("left");
        stream.close();
        await().atMost(SOON).until(() -> MODEL.hangUps() == 1 && count("left") == left + 1);
    }

    @Test
    void should_answer503_when_modelRefusesAndNobodyWaits() {
        MODEL.behave(Behaviour.REFUSE);
        assertProblem(ask("How long is leave?"), 503);
        assertThat(ask("How long is leave?", "/api/search").status()).as("search needs no model").isEqualTo(200);
    }

    @Test
    void should_answer422_when_promptIsTooLongForTheModel() {
        MODEL.behave(Behaviour.TOO_LONG);
        assertProblem(ask("How long is leave?"), 422);
    }

    /** Awaitility also reports an exception that ended any other thread meanwhile, such as the one that wrote to a client that left. */
    @RepeatedTest(10)
    void should_endQuietly_when_clientsLeaveAtAnyMoment() {
        MODEL.behave(Behaviour.STALL);
        final var left = count("left");
        final var asked = IntStream.range(0, 4).mapToObj(i -> ask("question " + i)).toList();
        asked.reversed().forEach(Stream::close);
        await().atMost(SOON).until(() -> count("left") == left + 4);
    }

    @Test
    void should_sendError_when_modelRefusesAfterWaiting() {
        MODEL.behave(Behaviour.STALL);
        final var first = ask("the first");
        final var second = ask("the second");
        assertThat(second.status()).isEqualTo(200);
        MODEL.behave(Behaviour.REFUSE);
        first.close();
        assertThat(second.rest()).singleElement().asString().startsWith("error {\"message\":");
    }

    @Test
    void should_sendErrorAndNoDone_when_modelIsSilentAfterIts200() {
        MODEL.behave(Behaviour.STALL);
        final var stream = ask("How long is leave?");
        assertThat(stream.rest()).extracting(event -> event.split(" ")[0]).containsExactly("sources", "error");
        assertThat(stream.comments).isPositive();
    }

    @Test
    void should_sendErrorAndNoDone_when_modelBreaksOff() {
        MODEL.behave(Behaviour.BREAK_OFF);
        assertThat(ask("How long is leave?").rest()).extracting(event -> event.split(" ")[0])
                .containsExactly("sources", "token", "error");
    }

    private double count(final String outcome) {
        return metrics.counter("rag.ask.questions", "outcome", outcome).count();
    }

    private static void assertProblem(final Stream response, final int status) {
        assertThat(response.status()).isEqualTo(status);
        assertThat(response.header("Content-Type")).startsWith("application/problem+json");
    }

    private Stream ask(final String question) {
        return ask(question, "/api/ask");
    }

    private Stream ask(final String question, final String path) {
        final var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json")
                .header("Accept", path.endsWith("ask") ? "text/event-stream" : "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"question\":\"" + question + "\"}")).build();
        try {
            final var stream = new Stream(http.send(request, HttpResponse.BodyHandlers.ofInputStream()));
            streams.add(stream);
            return stream;
        } catch (final IOException | InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    private static final class Stream implements AutoCloseable {

        private final HttpResponse<InputStream> response;
        private final BufferedReader lines;
        private int comments;

        private Stream(final HttpResponse<InputStream> response) {
            this.response = response;
            lines = new BufferedReader(new InputStreamReader(response.body(), StandardCharsets.UTF_8));
        }

        private int status() {
            return response.statusCode();
        }

        private String header(final String name) {
            return response.headers().firstValue(name).orElse("");
        }

        /** The next event as "name data", null at the end of the stream. */
        private String next() {
            var name = "";
            try {
                for (var line = lines.readLine(); line != null; line = lines.readLine()) {
                    if (line.startsWith(":")) {
                        comments++;
                    } else if (line.startsWith("event:")) {
                        name = line.substring(6);
                    } else if (line.startsWith("data:")) {
                        return name + " " + line.substring(5).stripLeading();
                    }
                }
                return null;
            } catch (final IOException e) {
                throw new IllegalStateException(e);
            }
        }

        private List<String> rest() {
            final var events = new ArrayList<String>();
            for (var event = next(); event != null; event = next()) {
                events.add(event);
            }
            return events;
        }

        @Override
        public void close() {
            try {
                response.body().close();
            } catch (final IOException e) {
                throw new IllegalStateException(e);
            }
        }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    @Import(AskQuestion.class)
    @EnableConfigurationProperties({AskProperties.class, ModelProperties.class})
    @ComponentScan(basePackages = {"org.poc.rag.ask.adapter.in.web", "org.poc.rag.ask.adapter.out.model"})
    static class WithoutDatabase {
    }
}
