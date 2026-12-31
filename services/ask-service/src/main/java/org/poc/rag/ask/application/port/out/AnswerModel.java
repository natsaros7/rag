package org.poc.rag.ask.application.port.out;

import java.util.Optional;
import org.poc.rag.ask.domain.Prompt;

public interface AnswerModel {

    /**
     * Returns when the model has accepted the prompt, before its first word.
     *
     * @throws PromptTooLongException    when the prompt is over its context
     * @throws ModelUnavailableException when it does not accept it for another reason
     */
    Answer start(Prompt prompt);

    /**
     * For one thread. Interrupting that thread ends a blocked {@link #next()} only if it is a virtual thread.
     */
    interface Answer extends AutoCloseable {

        /**
         * The next piece of text, empty at the end of the answer.
         *
         * @throws ModelUnavailableException when the answer breaks off or the model is silent for too long
         */
        Optional<String> next();

        /** The model's own measurement, known at the end of the answer, else 0. */
        double tokensPerSecond();

        /** Hangs up without reading the rest, which frees the model. */
        @Override
        void close();
    }
}
