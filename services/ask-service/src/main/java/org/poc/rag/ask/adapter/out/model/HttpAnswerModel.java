package org.poc.rag.ask.adapter.out.model;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.poc.rag.ask.application.port.out.AnswerModel;
import org.poc.rag.ask.application.port.out.ModelUnavailableException;
import org.poc.rag.ask.application.port.out.PromptTooLongException;
import org.poc.rag.ask.config.ModelProperties;
import org.poc.rag.ask.domain.Prompt;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Component
class HttpAnswerModel implements AnswerModel {

    private static final int MAX_ANSWER_TOKENS = 150;
    private static final String DATA = "data: ";

    private final RestClient client;
    private final JsonMapper json;

    HttpAnswerModel(final ModelProperties properties, final JsonMapper json) {
        // not the JDK's HttpClient: it has no limit for the silence between two reads
        final var requests = new SimpleClientHttpRequestFactory();
        requests.setConnectTimeout(properties.connectTimeout());
        requests.setReadTimeout(properties.silenceTimeout());
        client = RestClient.builder().baseUrl(properties.baseUrl()).requestFactory(requests).build();
        this.json = json;
    }

    @Override
    public Answer start(final Prompt prompt) {
        try {
            return client.post().uri("/v1/chat/completions")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of(
                            "messages", List.of(message("system", prompt.rules()), message("user", prompt.user())),
                            "stream", true,
                            "temperature", 0,
                            "max_tokens", MAX_ANSWER_TOKENS,
                            "chat_template_kwargs", Map.of("enable_thinking", false)))
                    .exchangeForRequiredValue((request, response) -> {
                        // closing the response would first read the answer to its end, closing its body hangs up
                        final var body = new BufferedReader(new InputStreamReader(response.getBody(), StandardCharsets.UTF_8));
                        if (response.getStatusCode().value() != 200) {
                            // the status alone does not tell a long prompt from a broken request
                            final var tooLong = body.lines().limit(20).anyMatch(line -> line.contains("exceed_context_size_error"));
                            body.close();
                            if (tooLong) {
                                throw new PromptTooLongException();
                            }
                            throw new ModelUnavailableException("the model answered " + response.getStatusCode().value());
                        }
                        return new StreamedAnswer(body);
                    }, false);
        } catch (final RestClientException e) {
            throw new ModelUnavailableException("the model did not answer", e);
        }
    }

    private static Map<String, String> message(final String role, final String content) {
        return Map.of("role", role, "content", content);
    }

    private final class StreamedAnswer implements Answer {

        private final BufferedReader body;
        private double tokensPerSecond;

        private StreamedAnswer(final BufferedReader body) {
            this.body = body;
        }

        @Override
        public Optional<String> next() {
            try {
                for (var line = body.readLine(); line != null; line = body.readLine()) {
                    if (line.equals(DATA + "[DONE]")) {
                        return Optional.empty();
                    }
                    if (line.startsWith(DATA)) {
                        final var text = text(json.readTree(line.substring(DATA.length())));
                        if (!text.isEmpty()) {
                            return Optional.of(text);
                        }
                    }
                }
            } catch (final IOException | JacksonException e) {
                throw new ModelUnavailableException("the model's answer broke off", e);
            }
            throw new ModelUnavailableException("the model's answer ended early");
        }

        private String text(final JsonNode event) {
            if (event.has("error")) {
                throw new ModelUnavailableException("the model reported an error");
            }
            tokensPerSecond = event.path("timings").path("predicted_per_second").asDouble(tokensPerSecond);
            return event.path("choices").path(0).path("delta").path("content").asString("");
        }

        @Override
        public double tokensPerSecond() {
            return tokensPerSecond;
        }

        @Override
        public void close() {
            try {
                body.close();
            } catch (final IOException e) {
                // the connection is gone either way
            }
        }
    }
}
