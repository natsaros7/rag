package org.poc.rag.ask;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/** Speaks the embedder's API. A vector counts the words of its text, so texts that share words are close. */
public final class StubEmbedder implements AutoCloseable {

    public static final int DIMENSIONS = 384;

    private static final ObjectMapper JSON = JsonMapper.builder().build();

    private final HttpServer server;
    private final List<List<String>> batches = new CopyOnWriteArrayList<>();
    private volatile int longestAccepted = Integer.MAX_VALUE;
    private volatile Duration delay = Duration.ZERO;
    private volatile String fixedAnswer;
    private volatile int fixedStatus;
    private volatile boolean stalls;

    public StubEmbedder() {
        try {
            server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        } catch (final IOException e) {
            throw new IllegalStateException(e);
        }
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.createContext("/v1/embeddings", this::answer);
        server.start();
    }

    public String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    /** Every batch received, refused ones included. */
    public List<List<String>> batches() {
        return List.copyOf(batches);
    }

    public void refuseTextsOver(final int characters) {
        longestAccepted = characters;
    }

    public void answerAfter(final Duration wait) {
        delay = wait;
    }

    /** The status and headers arrive, the body never does. */
    public void stallAfterHeaders() {
        stalls = true;
    }

    public void answerWith(final int status, final String body) {
        fixedStatus = status;
        fixedAnswer = body;
    }

    public void reset() {
        batches.clear();
        longestAccepted = Integer.MAX_VALUE;
        delay = Duration.ZERO;
        fixedAnswer = null;
        stalls = false;
    }

    @Override
    public void close() {
        server.stop(0);
    }

    public static float[] vector(final String text) {
        final var vector = new float[DIMENSIONS];
        vector[0] = 0.01f; // a text without words must not become a zero vector, which has no cosine distance
        for (final var word : text.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+")) {
            if (!word.isEmpty()) {
                vector[Math.floorMod(word.hashCode(), DIMENSIONS)] += 1;
            }
        }
        return vector;
    }

    private void answer(final HttpExchange exchange) throws IOException {
        final var input = JSON.readTree(exchange.getRequestBody()).get("input").valueStream()
                .map(node -> node.asString()).toList();
        batches.add(input);
        try {
            Thread.sleep(delay);
        } catch (final InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        if (stalls) {
            exchange.sendResponseHeaders(200, 100);
            exchange.getResponseBody().flush();
        } else if (fixedAnswer != null) {
            send(exchange, fixedStatus, fixedAnswer);
        } else if (input.stream().anyMatch(text -> text.length() > longestAccepted)) {
            send(exchange, 400, """
                    {"error":{"code":400,"message":"input (514 tokens) is too large to process. increase the physical \
                    batch size (current batch size: 512)","type":"invalid_request_error"}}""");
        } else {
            send(exchange, 200, embeddings(input));
        }
    }

    /** Last one first: the API names the position of each vector and does not promise an order. */
    private static String embeddings(final List<String> input) {
        return IntStream.iterate(input.size() - 1, i -> i >= 0, i -> i - 1)
                .mapToObj(i -> "{\"object\":\"embedding\",\"index\":" + i + ",\"embedding\":"
                        + JSON.writeValueAsString(vector(input.get(i))) + "}")
                .collect(Collectors.joining(",", "{\"object\":\"list\",\"data\":[", "],\"usage\":{\"total_tokens\":1}}"));
    }

    private static void send(final HttpExchange exchange, final int status, final String body) throws IOException {
        final var bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (var out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }
}
