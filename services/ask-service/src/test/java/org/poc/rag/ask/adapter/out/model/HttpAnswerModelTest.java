package org.poc.rag.ask.adapter.out.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.poc.rag.ask.StubModel;
import org.poc.rag.ask.StubModel.Behaviour;
import org.poc.rag.ask.application.port.out.AnswerModel.Answer;
import org.poc.rag.ask.application.port.out.ModelUnavailableException;
import org.poc.rag.ask.application.port.out.PromptTooLongException;
import org.poc.rag.ask.config.ModelProperties;
import org.poc.rag.ask.domain.Passage;
import org.poc.rag.ask.domain.Prompt;
import org.poc.rag.ask.domain.Question;
import tools.jackson.databind.json.JsonMapper;

class HttpAnswerModelTest {

    private static final Prompt PROMPT = Prompt.of(new Question("How long is parental leave?"),
            List.of(new Passage("doc", "Leave", "wiki", 0, "Sixteen weeks.", 0.9)), 2400);
    private static final Duration SILENCE = Duration.ofMillis(400);

    private final StubModel stub = new StubModel();
    private final HttpAnswerModel model = model(stub.baseUrl());

    @AfterEach
    void stop() throws IOException {
        stub.close();
    }

    @Test
    void should_handOutTokensOneByOne_when_modelAnswers() {
        stub.answer(Duration.ZERO, "Sixteen ", "weeks \\u00e9\\n", "[1].");
        try (var answer = model.start(PROMPT)) {
            assertThat(readAll(answer)).containsExactly("Sixteen ", "weeks é\n", "[1].");
            assertThat(answer.tokensPerSecond()).isEqualTo(21.5);
        }
        assertThat(stub.requests()).singleElement().asString()
                .startsWith("POST /v1/chat/completions ")
                .contains("\"stream\":true", "\"temperature\":0", "\"max_tokens\":150", "\"enable_thinking\":false",
                        "\"role\":\"system\"", "Question: How long is parental leave?");
    }

    @Test
    void should_keepReading_when_wholeAnswerTakesLongerThanTheSilenceLimit() {
        stub.answer(SILENCE.dividedBy(4), "a", "b", "c", "d", "e");
        try (var answer = model.start(PROMPT)) {
            assertThat(readAll(answer)).hasSize(5);
        }
    }

    @Test
    void should_fail_when_modelRefuses() {
        stub.behave(Behaviour.REFUSE);
        assertThatThrownBy(() -> model.start(PROMPT)).isInstanceOf(ModelUnavailableException.class);
    }

    @Test
    void should_sayTooLong_when_promptIsOverTheContext() {
        stub.behave(Behaviour.TOO_LONG);
        assertThatThrownBy(() -> model.start(PROMPT)).isInstanceOf(PromptTooLongException.class);
    }

    @Test
    void should_fail_when_nobodyListens() {
        assertThatThrownBy(() -> model("http://127.0.0.1:1").start(PROMPT)).isInstanceOf(ModelUnavailableException.class);
        assertThatThrownBy(() -> model("http://model.invalid").start(PROMPT)).isInstanceOf(ModelUnavailableException.class);
    }

    @ParameterizedTest
    @EnumSource(value = Behaviour.class, names = {"STALL", "BREAK_OFF", "REPORT_ERROR"})
    void should_fail_when_streamDoesNotEndWell(final Behaviour behaviour) {
        stub.behave(behaviour);
        try (var answer = model.start(PROMPT)) {
            assertThatThrownBy(() -> readAll(answer)).isInstanceOf(ModelUnavailableException.class);
        }
    }

    @Test
    void should_hangUpAtOnce_when_closedHalfWay() {
        stub.answer(Duration.ofMillis(100), "word ".repeat(100).split("(?<= )"));
        final var answer = model.start(PROMPT);
        assertThat(answer.next()).isPresent();
        final var start = System.nanoTime();
        answer.close();
        assertThat(Duration.ofNanos(System.nanoTime() - start)).as("does not read the rest first").isLessThan(Duration.ofSeconds(1));
        await().atMost(Duration.ofSeconds(2)).until(() -> stub.hangUps() == 1);
    }

    /** The web layer relies on this: it interrupts the reading thread when the client leaves. */
    @Test
    void should_hangUp_when_readingVirtualThreadIsInterrupted() throws InterruptedException {
        stub.behave(Behaviour.STALL);
        final var patient = new HttpAnswerModel(new ModelProperties(stub.baseUrl(), Duration.ofSeconds(1), Duration.ofSeconds(30)),
                JsonMapper.builder().build());
        final var failure = new AtomicReference<Exception>();
        final var stillInterrupted = new AtomicReference<Boolean>();
        final var reader = Thread.ofVirtual().start(() -> {
            try (var answer = patient.start(PROMPT)) {
                answer.next();
            } catch (final ModelUnavailableException e) {
                failure.set(e);
                stillInterrupted.set(Thread.currentThread().isInterrupted());
            }
        });
        await().until(() -> stub.requests().size() == 1);
        Thread.sleep(200); // it now blocks in the read
        reader.interrupt();
        assertThat(reader.join(Duration.ofSeconds(2))).isTrue();
        assertThat(failure.get()).isNotNull();
        assertThat(stillInterrupted.get()).isTrue();
        await().atMost(Duration.ofSeconds(2)).until(() -> stub.hangUps() == 1);
    }

    private static HttpAnswerModel model(final String baseUrl) {
        return new HttpAnswerModel(new ModelProperties(baseUrl, Duration.ofSeconds(1), SILENCE), JsonMapper.builder().build());
    }

    private static List<String> readAll(final Answer answer) {
        final var tokens = new ArrayList<String>();
        for (var token = answer.next(); token.isPresent(); token = answer.next()) {
            tokens.add(token.get());
        }
        return tokens;
    }
}
