package org.poc.rag.ask;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

/** Speaks the model server's streaming API over a bare socket, so that it sees at once when the caller hangs up. */
public final class StubModel implements AutoCloseable {

    /** What the server does after its headers. */
    public enum Behaviour { ANSWER, REFUSE, TOO_LONG, STALL, BREAK_OFF, REPORT_ERROR }

    private final ServerSocket server;
    private final List<String> requests = new CopyOnWriteArrayList<>();
    private final AtomicInteger hangUps = new AtomicInteger();
    private volatile Behaviour behaviour;
    private volatile List<String> tokens;
    private volatile Duration pause;

    public StubModel() {
        reset();
        try {
            server = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
        } catch (final IOException e) {
            throw new IllegalStateException(e);
        }
        Thread.ofVirtual().start(() -> {
            while (!server.isClosed()) {
                try {
                    final var socket = server.accept();
                    Thread.ofVirtual().start(() -> serve(socket));
                } catch (final IOException e) {
                    return;
                }
            }
        });
    }

    public String baseUrl() {
        return "http://127.0.0.1:" + server.getLocalPort();
    }

    public void behave(final Behaviour next) {
        behaviour = next;
    }

    /** @param before waited before every token */
    public void answer(final Duration before, final String... answer) {
        behaviour = Behaviour.ANSWER;
        pause = before;
        tokens = List.of(answer);
    }

    public List<String> requests() {
        return List.copyOf(requests);
    }

    /** How often a caller closed its connection before the answer was complete. */
    public int hangUps() {
        return hangUps.get();
    }

    public void reset() {
        requests.clear();
        hangUps.set(0);
        answer(Duration.ZERO, "Sixteen weeks ", "[1].");
    }

    @Override
    public void close() throws IOException {
        server.close();
    }

    private void serve(final Socket socket) {
        final var now = behaviour;
        try (socket) {
            requests.add(request(socket.getInputStream()));
            final var out = socket.getOutputStream();
            if (now == Behaviour.REFUSE) {
                out.write("HTTP/1.1 503 Service Unavailable\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
                return;
            }
            if (now == Behaviour.TOO_LONG) {
                final var body = "{\"error\":{\"code\":400,\"message\":\"request (4300 tokens) exceeds the available context size (4096 tokens), "
                        + "try increasing it\",\"type\":\"exceed_context_size_error\"}}";
                out.write(("HTTP/1.1 400 Bad Request\r\nContent-Length: " + body.length() + "\r\nConnection: close\r\n\r\n" + body)
                        .getBytes(StandardCharsets.US_ASCII));
                return;
            }
            final var watcher = Thread.ofVirtual().start(() -> watch(socket));
            out.write("HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\nTransfer-Encoding: chunked\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
            out.flush();
            if (now == Behaviour.STALL) {
                watcher.join();
                return;
            }
            event(out, "{\"choices\":[{\"delta\":{\"role\":\"assistant\",\"content\":null}}]}");
            for (final var token : tokens) {
                Thread.sleep(pause);
                event(out, "{\"choices\":[{\"delta\":{\"content\":\"" + token + "\"}}]}");
                if (now == Behaviour.BREAK_OFF) {
                    return;
                }
                if (now == Behaviour.REPORT_ERROR) {
                    event(out, "{\"error\":{\"code\":500,\"message\":\"the slot failed\"}}");
                    watcher.join();
                }
            }
            event(out, "{\"choices\":[{\"finish_reason\":\"stop\",\"delta\":{}}],\"timings\":{\"predicted_per_second\":21.5}}");
            event(out, "[DONE]");
            out.write("0\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
        } catch (final IOException e) {
            // the caller left while we wrote; the watcher counts it
        } catch (final InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void watch(final Socket socket) {
        try {
            if (socket.getInputStream().read() == -1) {
                hangUps.incrementAndGet();
            }
        } catch (final IOException e) {
            if (!socket.isClosed()) {
                hangUps.incrementAndGet(); // reset by the caller, not closed by us
            }
        }
    }

    private static void event(final OutputStream out, final String data) throws IOException {
        final var bytes = ("data: " + data + "\n\n").getBytes(StandardCharsets.UTF_8);
        out.write((Integer.toHexString(bytes.length) + "\r\n").getBytes(StandardCharsets.US_ASCII));
        out.write(bytes);
        out.write("\r\n".getBytes(StandardCharsets.US_ASCII));
        out.flush();
    }

    private static String request(final InputStream in) throws IOException {
        final var received = new StringBuilder();
        while (!isComplete(received)) {
            final var next = in.read();
            if (next == -1) {
                throw new IOException("the request broke off");
            }
            received.append((char) next);
        }
        return received.toString();
    }

    private static boolean isComplete(final StringBuilder received) {
        final var end = received.indexOf("\r\n\r\n");
        if (end < 0) {
            return false;
        }
        final var headers = received.substring(0, end).toLowerCase(Locale.ROOT);
        final var length = headers.indexOf("content-length:");
        return length < 0
                ? received.toString().endsWith("\r\n0\r\n\r\n")
                : received.length() == end + 4 + Integer.parseInt(headers.substring(length + 15).lines().findFirst().orElseThrow().strip());
    }
}
