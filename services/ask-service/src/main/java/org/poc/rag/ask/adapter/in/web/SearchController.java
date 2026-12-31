package org.poc.rag.ask.adapter.in.web;

import java.util.List;
import org.poc.rag.ask.application.SearchPassages;
import org.poc.rag.ask.domain.InvalidInputException;
import org.poc.rag.ask.domain.Passage;
import org.poc.rag.ask.domain.Question;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
class SearchController {

    private static final int DEFAULT_LIMIT = 5;
    private static final int MAX_LIMIT = 50;

    private final SearchPassages searchPassages;

    SearchController(final SearchPassages searchPassages) {
        this.searchPassages = searchPassages;
    }

    @PostMapping("/api/search")
    Found search(@RequestBody final SearchBody body) {
        final var limit = body.limit() == null ? DEFAULT_LIMIT : body.limit();
        if (limit < 1 || limit > MAX_LIMIT) {
            throw new InvalidInputException("limit must be 1 to " + MAX_LIMIT);
        }
        return new Found(searchPassages.search(new Question(body.question()), limit));
    }

    record SearchBody(String question, Integer limit) {
    }

    record Found(List<Passage> passages) {
    }
}
