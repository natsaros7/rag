package org.poc.rag.ask.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.poc.rag.ask.application.SearchPassages;
import org.poc.rag.ask.application.port.out.EmbedderUnavailableException;
import org.poc.rag.ask.application.port.out.TextTooLongException;
import org.poc.rag.ask.domain.Passage;
import org.poc.rag.ask.domain.Question;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

@WebMvcTest(SearchController.class)
class SearchControllerTest {

    @Autowired
    private MockMvcTester mvc;
    @MockitoBean
    private SearchPassages searchPassages;

    @Test
    void should_answerPassages_when_found() {
        when(searchPassages.search(new Question("why?"), 2))
                .thenReturn(List.of(new Passage("doc-1", "Title", "slack", 0, "Because.", 0.5)));
        assertThat(search("{\"question\":\" why? \",\"limit\":2}")).hasStatus(200).bodyJson().isStrictlyEqualTo("""
                {"passages":[{"documentId":"doc-1","title":"Title","source":"slack","position":0,"text":"Because.",
                "similarity":0.5}]}""");
    }

    @Test
    void should_askForFive_when_noLimitIsGiven() {
        assertThat(search("{\"question\":\"why?\"}")).hasStatus(200);
        verify(searchPassages).search(new Question("why?"), 5);
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 50})
    void should_accept_when_limitIsAtEitherEnd(final int limit) {
        assertThat(search("{\"question\":\"why?\",\"limit\":" + limit + "}")).hasStatus(200);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"question\":\"why?\",\"limit\":0}", "{\"question\":\"why?\",\"limit\":51}",
            "{\"question\":\"why?\",\"limit\":\"x\"}", "{\"question\":\"no\"}", "{}", "null", "[", ""})
    void should_answer400_when_requestIsInvalid(final String body) {
        assertThat(search(body)).hasStatus(400).hasContentType(MediaType.APPLICATION_PROBLEM_JSON);
        verifyNoInteractions(searchPassages);
    }

    @Test
    void should_answer400_when_questionIsTooLongForTheModel() {
        when(searchPassages.search(any(), anyInt())).thenThrow(new TextTooLongException());
        assertThat(search("{\"question\":\"why?\"}")).hasStatus(400).hasContentType(MediaType.APPLICATION_PROBLEM_JSON);
    }

    @Test
    void should_answer503_when_embedderIsUnavailable() {
        when(searchPassages.search(any(), anyInt())).thenThrow(new EmbedderUnavailableException("down"));
        assertThat(search("{\"question\":\"why?\"}")).hasStatus(503).hasContentType(MediaType.APPLICATION_PROBLEM_JSON);
    }

    private MvcTestResult search(final String body) {
        return mvc.post().uri("/api/search").contentType(MediaType.APPLICATION_JSON).content(body).exchange();
    }
}
