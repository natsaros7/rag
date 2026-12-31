package org.poc.rag.ask.domain;

import java.util.List;
import java.util.regex.Pattern;

public final class Citations {

    private static final Pattern CITATION = Pattern.compile("\\[(\\d{1,3}(?:\\s*,\\s*\\d{1,3})*)]");

    private Citations() {
    }

    /** The passage numbers that the answer cites, without those that no passage has. */
    public static List<Integer> in(final String answer, final int passagesSent) {
        return CITATION.matcher(answer).results()
                .flatMap(match -> Pattern.compile("\\s*,\\s*").splitAsStream(match.group(1)))
                .map(Integer::valueOf)
                .filter(number -> number >= 1 && number <= passagesSent)
                .distinct().sorted().toList();
    }
}
