package org.poc.rag.ask.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class QuestionTest {

    @Test
    void should_trim_when_surroundedBySpace() {
        assertThat(new Question(" \nwhy? ").text()).isEqualTo("why?");
    }

    @Test
    void should_accept_when_lengthIsAtEitherEnd() {
        assertThat(new Question("a".repeat(3)).text()).hasSize(3);
        assertThat(new Question(" " + "a".repeat(1000) + " ").text()).hasSize(1000);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"  a  ", "ab", "why\u0000?", "why\ud800?"})
    void should_refuse_when_tooShortOrUnreadable(final String text) {
        assertThatThrownBy(() -> new Question(text)).isInstanceOf(InvalidInputException.class);
    }

    @Test
    void should_refuse_when_over1000() {
        assertThatThrownBy(() -> new Question("a".repeat(1001))).isInstanceOf(InvalidInputException.class);
    }
}
