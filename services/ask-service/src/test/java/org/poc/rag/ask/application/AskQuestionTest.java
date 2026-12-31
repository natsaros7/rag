package org.poc.rag.ask.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.poc.rag.ask.application.port.out.AnswerModel;
import org.poc.rag.ask.application.port.out.ModelUnavailableException;
import org.poc.rag.ask.config.AskProperties;
import org.poc.rag.ask.domain.Passage;
import org.poc.rag.ask.domain.Prompt;
import org.poc.rag.ask.domain.Question;

class AskQuestionTest {

    private static final Question QUESTION = new Question("How long is parental leave?");

    private final SearchPassages search = mock(SearchPassages.class);
    private final FakeModel model = new FakeModel();
    private final SimpleMeterRegistry metrics = new SimpleMeterRegistry();
    private final AskQuestion ask = new AskQuestion(search, model, new AskProperties(0.6, 2400, 1, Duration.ofSeconds(5)), metrics);

    @Test
    void should_nameCitedPassages_when_citationIsSplitOverTokens() {
        found(0.9, 0.8);
        model.tokens = List.of("Sixteen weeks [", "2", "], not [7].");
        final var heard = run();
        assertThat(heard.events).containsExactly("sources 2", "Sixteen weeks [", "2", "], not [7].", "done");
        assertThat(heard.outcome.citations()).containsExactly(2);
        assertThat(heard.outcome.answered()).isTrue();
        assertThat(heard.outcome.grounded()).isTrue();
        assertThat(count("answered")).isEqualTo(1);
        assertThat(metrics.get("rag.ask.tokens.per.second").summary().mean()).isEqualTo(20);
        assertThat(model.closed).isEqualTo(1);
    }

    @Test
    void should_reportNotGrounded_when_nothingValidIsCited() {
        found(0.9);
        model.tokens = List.of("Sixteen weeks [3].");
        final var outcome = run().outcome;
        assertThat(outcome.answered()).isTrue();
        assertThat(outcome.grounded()).isFalse();
        assertThat(count("not_grounded")).isEqualTo(1);
    }

    @Test
    void should_notCallModel_when_bestPassageIsBelowFloor() {
        found(0.5999);
        assertNotInDocuments(run());
        when(search.search(any(), anyInt())).thenReturn(List.of());
        assertNotInDocuments(run());
        assertThat(model.prompts).isEmpty();
        assertThat(count("not_answered")).isEqualTo(2);
    }

    @Test
    void should_callModel_when_bestPassageIsExactlyAtFloor() {
        found(0.6);
        run();
        assertThat(model.prompts).hasSize(1);
    }

    @ParameterizedTest
    @ValueSource(strings = {"This is not in the documents.", " this is not in the documents\n",
            "The passages say nothing about a tournament. This is not in the documents."})
    void should_reportNotAnswered_when_modelDeclines(final String answer) {
        found(0.9);
        model.tokens = List.of(answer);
        final var outcome = run().outcome;
        assertThat(outcome.answered()).isFalse();
        assertThat(outcome.citations()).isEmpty();
        assertThat(count("not_answered")).isEqualTo(1);
    }

    @Test
    void should_reportAnswered_when_modelCitesPassageAndDeclinesTheRest() {
        found(0.9);
        model.tokens = List.of("Sixteen weeks [1]. The pay: this is not in the documents.");
        final var outcome = run().outcome;
        assertThat(outcome.answered()).isTrue();
        assertThat(outcome.citations()).containsExactly(1);
    }

    @Test
    void should_giveSlotBack_when_anythingFails() {
        found(0.9);
        model.refuses = true;
        assertThatThrownBy(() -> ask.prepare(QUESTION)).isInstanceOf(ModelUnavailableException.class);
        model.refuses = false;
        model.tokens = List.of();
        assertThat(run().events).as("an empty answer").containsExactly("sources 1", "failed");
        model.tokens = List.of("a", "b");
        final var gone = new Heard();
        gone.leavesAt = "a";
        ask.prepare(QUESTION).run(gone);
        assertThat(gone.events).as("nothing is sent to a client that left").containsExactly("sources 1", "a");
        final var goneAtTheEnd = new Heard();
        goneAtTheEnd.leavesAt = "failed";
        model.tokens = List.of();
        ask.prepare(QUESTION).run(goneAtTheEnd);

        assertThat(count("failed")).isEqualTo(3);
        assertThat(count("left")).isEqualTo(1);
        model.tokens = List.of("fine");
        assertThat(run().events).endsWith("done");
        assertThat(model.closed).isEqualTo(model.prompts.size() - 1); // all but the refused one
    }

    @Test
    void should_hangUpOnModel_when_clientLeftBeforeTheAnswerRuns() {
        found(0.9);
        final var pending = ask.prepare(QUESTION);
        final var heard = new Heard();
        Thread.currentThread().interrupt();
        pending.run(heard);
        assertThat(Thread.interrupted()).isTrue();
        assertThat(heard.events).isEmpty();
        assertThat(model.closed).isEqualTo(1);
        assertThat(count("left")).isEqualTo(1);
        assertThat(run().events).endsWith("done");
    }

    @Test
    void should_giveSlotBack_when_modelCallDiesWithAnError() {
        found(0.9);
        model.dies = true;
        assertThatThrownBy(() -> ask.prepare(QUESTION)).isInstanceOf(OutOfMemoryError.class);
        model.dies = false;
        assertThat(run().events).endsWith("done");
    }

    @Test
    void should_refuse_when_queueIsFull() {
        found(0.9);
        final var first = ask.prepare(QUESTION);
        final var second = ask.prepare(QUESTION);
        assertThatThrownBy(() -> ask.prepare(QUESTION)).isInstanceOf(QueueFullException.class);
        assertThat(model.prompts).as("the second waits").hasSize(1);
        first.run(new Heard());
        second.run(new Heard());
        assertThat(model.prompts).hasSize(2);
        assertThat(count("rejected")).isEqualTo(1);
    }

    private void found(final double... similarities) {
        final var passages = new ArrayList<Passage>();
        for (final var similarity : similarities) {
            passages.add(new Passage("doc", "Leave", "wiki", passages.size(), "Sixteen weeks.", similarity));
        }
        when(search.search(any(), anyInt())).thenReturn(passages);
    }

    private Heard run() {
        final var heard = new Heard();
        ask.prepare(QUESTION).run(heard);
        return heard;
    }

    private double count(final String outcome) {
        return metrics.counter("rag.ask.questions", "outcome", outcome).count();
    }

    private static void assertNotInDocuments(final Heard heard) {
        assertThat(heard.events).containsExactly("sources 0", Prompt.NOT_FOUND, "done");
        assertThat(heard.outcome.answered()).isFalse();
        assertThat(heard.outcome.grounded()).isFalse();
    }

    private static final class Heard implements AnswerListener {

        private final List<String> events = new ArrayList<>();
        private String leavesAt = "";
        private Outcome outcome;

        @Override
        public void sources(final List<Passage> passages) {
            hear("sources " + passages.size());
        }

        @Override
        public void token(final String text) {
            hear(text);
        }

        @Override
        public void done(final Outcome result) {
            outcome = result;
            hear("done");
        }

        @Override
        public void failed() {
            hear("failed");
        }

        private void hear(final String event) {
            events.add(event);
            if (event.equals(leavesAt)) {
                throw new ListenerGoneException(new IllegalStateException());
            }
        }
    }

    private static final class FakeModel implements AnswerModel {

        private final List<Prompt> prompts = new ArrayList<>();
        private List<String> tokens = List.of("Sixteen weeks [1].");
        private boolean refuses;
        private boolean dies;
        private int closed;

        @Override
        public Answer start(final Prompt prompt) {
            prompts.add(prompt);
            if (dies) {
                throw new OutOfMemoryError("test");
            }
            if (refuses) {
                throw new ModelUnavailableException("refused");
            }
            final Iterator<String> rest = tokens.iterator();
            return new Answer() {
                @Override
                public Optional<String> next() {
                    return rest.hasNext() ? Optional.of(rest.next()) : Optional.empty();
                }

                @Override
                public double tokensPerSecond() {
                    return 20;
                }

                @Override
                public void close() {
                    closed++;
                }
            };
        }
    }
}
