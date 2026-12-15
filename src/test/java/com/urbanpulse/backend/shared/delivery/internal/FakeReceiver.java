package com.urbanpulse.backend.shared.delivery.internal;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;

/**
 * Receptor simulado para los tests del canal de entrega (spec shared/004): el servidor HTTP del JDK en un puerto libre.
 * Cada petición recibe la siguiente respuesta de la cola (o la de por defecto) y queda apuntada.
 */
final class FakeReceiver implements AutoCloseable {

    /** Una respuesta del receptor: su código, cuánto tarda, sus cabeceras y si corta la conexión sin responder. */
    record Reply(int status, Duration delay, Map<String, String> headers, boolean dropConnection) {

        static Reply status(int status) {
            return new Reply(status, Duration.ZERO, Map.of(), false);
        }

        static Reply slow(int status, Duration delay) {
            return new Reply(status, delay, Map.of(), false);
        }

        static Reply withHeader(int status, String name, String value) {
            return new Reply(status, Duration.ZERO, Map.of(name, value), false);
        }

        static Reply drop() {
            return new Reply(0, Duration.ZERO, Map.of(), true);
        }
    }

    /** Lo que llegó en una petición. */
    record Received(String serviceKey, String requestId, String contentType, String body, long atNanos) {
    }

    private final HttpServer server;
    private final ConcurrentLinkedQueue<Reply> replies = new ConcurrentLinkedQueue<>();
    private final List<Received> received = new CopyOnWriteArrayList<>();
    private volatile Reply fallback = Reply.status(201);

    FakeReceiver() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(Executors.newCachedThreadPool());
        server.createContext("/", this::handle);
        server.start();
    }

    String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/internal/v1/events";
    }

    void reply(Reply... next) {
        replies.addAll(List.of(next));
    }

    void replyAlways(Reply reply) {
        fallback = reply;
    }

    List<Received> received() {
        return received;
    }

    private void handle(HttpExchange exchange) throws IOException {
        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        received.add(new Received(exchange.getRequestHeaders().getFirst("X-Service-Key"),
                exchange.getRequestHeaders().getFirst("X-Request-ID"),
                exchange.getRequestHeaders().getFirst("Content-Type"), body, System.nanoTime()));
        Reply reply = replies.poll();
        if (reply == null) {
            reply = fallback;
        }
        try {
            if (!reply.delay().isZero()) {
                Thread.sleep(reply.delay().toMillis());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        if (reply.dropConnection()) {
            exchange.close();
            return;
        }
        reply.headers().forEach((name, value) -> exchange.getResponseHeaders().add(name, value));
        exchange.sendResponseHeaders(reply.status(), -1);
        exchange.close();
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
