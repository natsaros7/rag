package org.poc.rag.ask.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class CitationsTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', nullValues = "none", value = {
            "Sixteen weeks [1].               | 1",
            "Sixteen weeks [1][2].            | 1 2",
            "Sixteen weeks [1, 2].            | 1 2",
            "Twice [2], and again [2] and [1] | 1 2",
            "One real, one not [1, 9]         | 1",
            "Unknown passage [9]              | none",
            "Zero is no passage [0]           | none",
            "A year [2024] and a long number [99999999999999999999] | none",
            "Not a citation: [a], [], [1      | none",
            "No citation at all               | none"})
    void should_keepOnlySentPassages_when_reading(final String answer, final String expected) {
        assertThat(Citations.in(answer, 3)).isEqualTo(expected == null ? List.of()
                : Arrays.stream(expected.split(" ")).map(Integer::valueOf).toList());
    }
}
