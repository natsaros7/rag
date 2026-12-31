package org.poc.rag.ask.adapter.out.embedder;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import org.poc.rag.ask.application.port.out.Embedder;
import org.poc.rag.ask.application.port.out.EmbedderUnavailableException;
import org.poc.rag.ask.application.port.out.TextTooLongException;
import org.poc.rag.ask.config.EmbedderProperties;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
class HttpEmbedder implements Embedder {

    private static final int DIMENSIONS = 384;

    private final HttpClient http;
    private final RestClient client;

    HttpEmbedder(final EmbedderProperties properties) {
        http = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(properties.connectTimeout())
                .build();
        client = RestClient.builder().baseUrl(properties.baseUrl()).build();
    }

    @Override
    public List<float[]> embed(final List<String> texts, final Duration timeout) {
        final var vectors = vectors(call(texts, timeout), texts.size());
        if (vectors.size() != texts.size()) {
            throw new EmbedderUnavailableException("the embedder did not answer with one vector per text");
        }
        return vectors;
    }

    private Response call(final List<String> texts, final Duration timeout) {
        final var requests = new JdkClientHttpRequestFactory(http);
        requests.setReadTimeout(timeout);
        try {
            return client.mutate().requestFactory(requests).build()
                    .post().uri("/v1/embeddings")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(new Request(texts))
                    .retrieve().body(Response.class);
        } catch (final HttpClientErrorException.BadRequest e) {
            // the status alone does not tell a long text from a broken request
            if (e.getResponseBodyAsString().contains("too large to process")) {
                throw new TextTooLongException();
            }
            throw new EmbedderUnavailableException("the embedder refused the request", e);
        } catch (final RestClientException e) {
            throw new EmbedderUnavailableException("the embedder did not answer", e);
        }
    }

    private static List<float[]> vectors(final Response response, final int expected) {
        if (response == null || response.data() == null) {
            return List.of();
        }
        final var vectors = new float[expected][];
        response.data().stream()
                .filter(item -> item != null && item.index() >= 0 && item.index() < expected)
                .filter(item -> item.embedding() != null && item.embedding().length == DIMENSIONS)
                .forEach(item -> vectors[item.index()] = item.embedding());
        return Arrays.stream(vectors).filter(Objects::nonNull).toList();
    }

    private record Request(List<String> input) {
    }

    private record Response(List<Item> data) {
    }

    private record Item(int index, float[] embedding) {
    }
}
