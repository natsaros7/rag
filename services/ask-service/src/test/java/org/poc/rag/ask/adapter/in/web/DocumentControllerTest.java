package org.poc.rag.ask.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.poc.rag.ask.application.StoreDocument;
import org.poc.rag.ask.application.TextNotEmbeddableException;
import org.poc.rag.ask.application.port.out.EmbedderUnavailableException;
import org.poc.rag.ask.application.port.out.PassageIndex;
import org.poc.rag.ask.application.port.out.StoredDocument;
import org.poc.rag.ask.domain.DocumentId;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.TransactionTimedOutException;
import tools.jackson.databind.ObjectMapper;

@WebMvcTest(DocumentController.class)
class DocumentControllerTest {

    private static final int MAX_BYTES = 200_000;

    @Autowired
    private MockMvcTester mvc;
    @Autowired
    private ObjectMapper json;
    @MockitoBean
    private StoreDocument storeDocument;
    @MockitoBean
    private PassageIndex index;

    @Test
    void should_answerIdAndVersion_when_documentIsStored() {
        when(storeDocument.store(any())).thenReturn(3L);
        assertThat(put("doc-1", body(Map.of()))).hasStatus(200).bodyJson().isStrictlyEqualTo(
                "{\"id\":\"doc-1\",\"version\":3}");
    }

    @Test
    void should_accept_when_textIsExactlyAtTheLimit() {
        assertThat(put("doc-1", body(Map.of("text", "é".repeat(MAX_BYTES / 2))))).hasStatus(200);
    }

    @Test
    void should_answer413_when_textIsOneByteOver() {
        assertRefused(put("doc-1", body(Map.of("text", "é".repeat(MAX_BYTES / 2) + "a"))), 413);
    }

    @ParameterizedTest
    @ValueSource(strings = {"title", "text", "source"})
    void should_answer400_when_fieldIsMissingOrEmpty(final String field) {
        final var missing = body(Map.of());
        missing.remove(field);
        assertRefused(put("doc-1", missing), 400);
        assertRefused(put("doc-1", body(Map.of(field, ""))), 400);
    }

    @Test
    void should_answer400_when_fieldIsTooLong() {
        assertRefused(put("doc-1", body(Map.of("title", "t".repeat(10_001)))), 400);
        assertRefused(put("doc-1", body(Map.of("source", "s".repeat(101)))), 400);
    }

    @ParameterizedTest
    @ValueSource(strings = {"a b", "a.b", "é"})
    void should_answer400_when_idHasOtherCharacters(final String id) {
        assertRefused(put(id, body(Map.of())), 400);
        assertRefused(mvc.get().uri("/api/documents/{id}", id).exchange(), 400);
        assertRefused(mvc.delete().uri("/api/documents/{id}", id).exchange(), 400);
    }

    @Test
    void should_answer400_when_groupsAreSent() {
        assertRefused(put("doc-1", body(Map.of("groups", List.of("hr")))), 400);
        assertRefused(put("doc-1", body(Map.of("groups", List.of()))), 400);
    }

    @Test
    void should_accept_when_groupsAreNull() {
        final var body = body(Map.of());
        body.put("groups", null);
        assertThat(put("doc-1", body)).hasStatus(200);
    }

    @Test
    void should_answer400_when_bodyIsNotJson() {
        assertRefused(mvc.put().uri("/api/documents/doc-1").contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":").exchange(), 400);
    }

    @ParameterizedTest
    @ValueSource(strings = {"\\u0000", "\\ud800"})
    void should_answer400_when_textCannotBeStored(final String escape) {
        assertRefused(mvc.put().uri("/api/documents/doc-1").contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"t\",\"source\":\"s\",\"text\":\"a" + escape + "b\"}").exchange(), 400);
    }

    @Test
    void should_answer503_when_databaseIsUnavailable() {
        for (final var problem : List.of(new QueryTimeoutException("slow"), new TransactionTimedOutException("slow"),
                new CannotCreateTransactionException("none"), new DataAccessResourceFailureException("down"))) {
            doThrow(problem).when(storeDocument).store(any());
            assertThat(put("doc-1", body(Map.of()))).hasStatus(503).hasContentType(MediaType.APPLICATION_PROBLEM_JSON);
        }
    }

    @Test
    void should_answer422_when_textCannotBeEmbedded() {
        when(storeDocument.store(any())).thenThrow(new TextNotEmbeddableException());
        assertThat(put("doc-1", body(Map.of()))).hasStatus(422).hasContentType(MediaType.APPLICATION_PROBLEM_JSON);
    }

    @Test
    void should_answer503_when_embedderIsUnavailable() {
        when(storeDocument.store(any())).thenThrow(new EmbedderUnavailableException("down"));
        assertThat(put("doc-1", body(Map.of()))).hasStatus(503).hasContentType(MediaType.APPLICATION_PROBLEM_JSON);
    }

    @Test
    void should_answerDocumentOr404_when_read() {
        when(index.find(new DocumentId("doc-1")))
                .thenReturn(Optional.of(new StoredDocument("doc-1", 2, "Title", "slack", 4)));
        assertThat(mvc.get().uri("/api/documents/doc-1")).hasStatus(200).bodyJson().isStrictlyEqualTo(
                "{\"id\":\"doc-1\",\"version\":2,\"title\":\"Title\",\"source\":\"slack\",\"chunks\":4}");
        assertThat(mvc.get().uri("/api/documents/doc-2")).hasStatus(404).hasContentType(MediaType.APPLICATION_PROBLEM_JSON);
    }

    @Test
    void should_answer204_when_deleted() {
        assertThat(mvc.delete().uri("/api/documents/doc-1")).hasStatus(204);
    }

    private void assertRefused(final MvcTestResult result, final int status) {
        assertThat(result).hasStatus(status).hasContentType(MediaType.APPLICATION_PROBLEM_JSON);
        verifyNoInteractions(storeDocument, index);
    }

    private MvcTestResult put(final String id, final Map<String, Object> body) {
        return mvc.put().uri("/api/documents/{id}", id).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body)).exchange();
    }

    private static Map<String, Object> body(final Map<String, Object> changes) {
        final var body = new LinkedHashMap<String, Object>(Map.of("title", "Title", "text", "Text", "source", "slack"));
        body.putAll(changes);
        return body;
    }
}
