package org.poc.rag.ask.application;

import io.micrometer.core.instrument.DistributionSummary;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import org.poc.rag.ask.application.AnswerListener.Outcome;
import org.poc.rag.ask.application.port.out.AnswerModel;
import org.poc.rag.ask.application.port.out.AnswerModel.Answer;
import org.poc.rag.ask.application.port.out.ModelUnavailableException;
import org.poc.rag.ask.application.port.out.PromptTooLongException;
import org.poc.rag.ask.config.AskProperties;
import org.poc.rag.ask.domain.Citations;
import org.poc.rag.ask.domain.Passage;
import org.poc.rag.ask.domain.Prompt;
import org.poc.rag.ask.domain.Question;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class AskQuestion {

    /** More than fit into the prompt, unless many are short. */
    private static final int CANDIDATES = 10;
    private static final Logger LOG = LoggerFactory.getLogger(AskQuestion.class);

    private final SearchPassages searchPassages;
    private final AnswerModel model;
    private final AskProperties settings;
    private final MeterRegistry metrics;
    private final ModelSlot slot;
    private final DistributionSummary passagesSent;
    private final DistributionSummary tokensPerSecond;

    public AskQuestion(final SearchPassages searchPassages, final AnswerModel model, final AskProperties settings,
            final MeterRegistry metrics) {
        this.searchPassages = searchPassages;
        this.model = model;
        this.settings = settings;
        this.metrics = metrics;
        slot = new ModelSlot(settings.queue());
        passagesSent = metrics.summary("rag.ask.passages");
        tokensPerSecond = metrics.summary("rag.ask.tokens.per.second");
    }

    /**
     * Does all that can still be refused: the search, the place in the queue and, when nobody is ahead, the call to the model.
     * The caller has to run the result, which gives the place back.
     *
     * @throws QueueFullException        when too many questions wait
     * @throws ModelUnavailableException when the model does not answer
     * @throws PromptTooLongException    when the model cannot read that much
     */
    public PendingAnswer prepare(final Question question) {
        final var started = System.nanoTime();
        final var passages = searchPassages.search(question, CANDIDATES);
        if (passages.isEmpty() || passages.getFirst().similarity() < settings.relevanceFloor()) {
            return listener -> notInDocuments(listener, started);
        }
        final var searched = System.nanoTime();
        final var prompt = Prompt.of(question, passages, settings.contextChars());
        final var ticket = slot.tryEnter().orElseThrow(() -> {
            count("rejected");
            return new QueueFullException();
        });
        try {
            final var answer = ticket.holdsSlot() ? model.start(prompt) : null;
            return listener -> run(new Run(prompt, ticket, answer, listener, started, searched));
        } catch (final RuntimeException | Error e) { // a slot that is not given back would stop all answers
            ticket.close();
            count("failed");
            throw e;
        }
    }

    private void notInDocuments(final AnswerListener listener, final long started) {
        try {
            listener.sources(List.of());
            listener.token(Prompt.NOT_FOUND);
            listener.done(new Outcome(List.of(), false, false, Duration.ZERO, since(started), since(started)));
            count("not_answered");
        } catch (final RuntimeException e) {
            end(listener, e);
        }
    }

    private void run(final Run run) {
        try (var ticket = run.ticket(); var started = run.answer()) {
            ticket.await();
            final var queued = started == null ? since(run.searched()) : Duration.ZERO;
            metrics.timer("rag.ask.queue").record(queued);
            if (started != null) {
                write(run, started, queued);
            } else {
                try (var answer = model.start(run.prompt())) {
                    write(run, answer, queued);
                }
            }
        } catch (final InterruptedException e) {
            Thread.currentThread().interrupt();
            count("left");
        } catch (final RuntimeException e) {
            end(run.listener(), e);
        }
    }

    private void write(final Run run, final Answer answer, final Duration queued) {
        final var sent = run.prompt().passages();
        passagesSent.record(sent.size());
        run.listener().sources(sent);
        final var text = new StringBuilder();
        Duration firstWord = null;
        for (var token = answer.next(); token.isPresent(); token = answer.next()) {
            if (firstWord == null) {
                firstWord = since(run.started());
                metrics.timer("rag.ask.first.word").record(firstWord);
            }
            text.append(token.get());
            run.listener().token(token.get());
        }
        if (firstWord == null) {
            throw new ModelUnavailableException("the model's answer was empty");
        }
        final var total = since(run.started());
        final var citations = Citations.in(text.toString(), sent.size());
        final var answered = !citations.isEmpty() || !declines(text.toString());
        run.listener().done(new Outcome(citations, answered, !citations.isEmpty(), queued, firstWord, total));
        metrics.timer("rag.ask.answer").record(total);
        tokensPerSecond.record(answer.tokensPerSecond());
        count(!answered ? "not_answered" : citations.isEmpty() ? "not_grounded" : "answered");
    }

    /** A small model likes to add a sentence of its own to the one it was given, or to drop the full stop. */
    private static boolean declines(final String answer) {
        final var sentence = Prompt.NOT_FOUND.substring(0, Prompt.NOT_FOUND.length() - 1);
        return answer.toLowerCase(Locale.ROOT).contains(sentence.toLowerCase(Locale.ROOT));
    }

    private void end(final AnswerListener listener, final RuntimeException cause) {
        if (Thread.currentThread().isInterrupted() || cause instanceof ListenerGoneException) {
            count("left");
            return;
        }
        // the type only: messages from the JSON parser can quote the answer
        LOG.warn("an answer failed ({}, {})", cause.getClass().getSimpleName(),
                cause.getCause() == null ? "no cause" : cause.getCause().getClass().getSimpleName());
        count("failed");
        try {
            listener.failed();
        } catch (final ListenerGoneException e) {
            // left at the same moment, so there is nobody to tell
        }
    }

    private void count(final String outcome) {
        metrics.counter("rag.ask.questions", "outcome", outcome).increment();
    }

    private static Duration since(final long started) {
        return Duration.ofNanos(System.nanoTime() - started);
    }

    /** @param answer null when the question has to wait first */
    private record Run(Prompt prompt, ModelSlot.Ticket ticket, Answer answer, AnswerListener listener, long started, long searched) {
    }

    /** Has to run on a virtual thread; interrupting it stops the answer and frees the model, see {@link Answer}. */
    @FunctionalInterface
    public interface PendingAnswer {
        void run(AnswerListener listener);
    }
}
