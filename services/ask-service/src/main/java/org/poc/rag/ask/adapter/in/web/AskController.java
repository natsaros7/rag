package org.poc.rag.ask.adapter.in.web;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import org.poc.rag.ask.application.AnswerListener;
import org.poc.rag.ask.application.AskQuestion;
import org.poc.rag.ask.application.ListenerGoneException;
import org.poc.rag.ask.config.AskProperties;
import org.poc.rag.ask.domain.Passage;
import org.poc.rag.ask.domain.Question;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
class AskController {

    private final AskQuestion askQuestion;
    private final AskProperties settings;

    AskController(final AskQuestion askQuestion, final AskProperties settings) {
        this.askQuestion = askQuestion;
        this.settings = settings;
    }

    @PostMapping("/api/ask")
    SseEmitter ask(@RequestBody final AskBody body) {
        final var question = new Question(body.question());
        final var emitter = new SseEmitter(0L); // no limit here: without the 0 Tomcat ends the stream after 30 s
        final var events = new Events(emitter);
        final var pending = askQuestion.prepare(question); // from here to the start of the worker nothing may fail
        final var worker = Thread.ofVirtual().name("answer").unstarted(() -> {
            try {
                pending.run(events);
            } finally {
                events.end();
            }
        });
        emitter.onError(e -> worker.interrupt());
        emitter.onCompletion(worker::interrupt);
        worker.start();
        Thread.ofVirtual().name("heartbeat").start(() -> events.beatUntilQuiet(worker));
        return emitter;
    }

    /** Writes the answer as server-sent events. The emitter takes one write at a time, so the heartbeat cannot split an event. */
    private final class Events implements AnswerListener {

        private final SseEmitter emitter;
        private final CountDownLatch quiet = new CountDownLatch(1);

        private Events(final SseEmitter emitter) {
            this.emitter = emitter;
        }

        @Override
        public void sources(final List<Passage> passages) {
            send("sources", new Sources(IntStream.range(0, passages.size())
                    .mapToObj(i -> Source.of(i + 1, passages.get(i))).toList()));
        }

        @Override
        public void token(final String text) {
            quiet.countDown();
            send("token", new Token(text));
        }

        @Override
        public void done(final Outcome outcome) {
            send("done", new Done(outcome.citations(), outcome.answered(), outcome.grounded(),
                    new Timings(outcome.queued().toMillis(), outcome.firstWord().toMillis(), outcome.total().toMillis())));
        }

        @Override
        public void failed() {
            send("error", new Failure("the answer broke off"));
        }

        private void end() {
            quiet.countDown();
            try {
                emitter.complete();
            } catch (final IllegalStateException e) {
                // the client left, and the server has ended the request already
            }
        }

        private void send(final String name, final Object data) {
            write(SseEmitter.event().name(name).data(data, MediaType.APPLICATION_JSON));
        }

        private void write(final SseEmitter.SseEventBuilder event) {
            try {
                emitter.send(event);
            } catch (final IOException | IllegalStateException e) {
                throw new ListenerGoneException(e);
            }
        }

        private void beatUntilQuiet(final Thread worker) {
            try {
                while (!quiet.await(settings.heartbeat().toMillis(), TimeUnit.MILLISECONDS)) {
                    write(SseEmitter.event().comment("waiting"));
                }
            } catch (final ListenerGoneException e) {
                worker.interrupt();
            } catch (final InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    record AskBody(String question) {
    }

    record Sources(List<Source> passages) {
    }

    record Source(int number, String documentId, String title, String source, int position, String text, double similarity) {

        private static Source of(final int number, final Passage passage) {
            return new Source(number, passage.documentId(), passage.title(), passage.source(), passage.position(),
                    passage.text(), passage.similarity());
        }
    }

    record Token(String text) {
    }

    record Done(List<Integer> citations, boolean answered, boolean grounded, Timings timings) {
    }

    record Timings(long queueMs, long firstWordMs, long totalMs) {
    }

    record Failure(String message) {
    }
}
