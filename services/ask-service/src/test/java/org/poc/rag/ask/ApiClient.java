package org.poc.rag.ask;

import java.util.Map;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestClient;

/** Returns every status as a response instead of throwing. */
public final class ApiClient {

    private final RestClient client;

    public ApiClient(final int port) {
        client = RestClient.builder().baseUrl("http://localhost:" + port)
                .defaultStatusHandler(status -> true, (request, response) -> { })
                .build();
    }

    public ResponseEntity<String> put(final String id, final String title, final String text) {
        return client.put().uri("/api/documents/{id}", id).contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("title", title, "text", text, "source", "slack")).retrieve().toEntity(String.class);
    }

    public ResponseEntity<String> search(final String question) {
        return client.post().uri("/api/search").contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("question", question)).retrieve().toEntity(String.class);
    }

    /** The whole event stream, or the error answer. */
    public String ask(final String question) {
        return client.post().uri("/api/ask").contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("question", question)).retrieve().body(String.class);
    }

    public ResponseEntity<String> get(final String path) {
        return client.get().uri(path).retrieve().toEntity(String.class);
    }

    public ResponseEntity<String> delete(final String id) {
        return client.method(HttpMethod.DELETE).uri("/api/documents/{id}", id).retrieve().toEntity(String.class);
    }

}
