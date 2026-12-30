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
public final class FakeReceiver implements AutoCloseable {

    /**
     * Una respuesta del receptor: su código, cuánto tarda, sus cabeceras, si corta la conexión sin responder, su cuerpo
     * (null, sin cuerpo) y si, después de enviar las cabeceras, se queda callado sin enviar el cuerpo (spec shared/006).
     */
    public record Reply(int status, Duration delay, Map<String, String> headers, boolean dropConnection, String body,
                        boolean stallBody) {

        public static Reply status(int status) {
            return new Reply(status, Duration.ZERO, Map.of(), false, null, false);
        }

        public static Reply slow(int status, Duration delay) {
            return new Reply(status, delay, Map.of(), false, null, false);
        }

        public static Reply withHeader(int status, String name, String value) {
            return new Reply(status, Duration.ZERO, Map.of(name, value), false, null, false);
        }

        public static Reply drop() {
            return new Reply(0, Duration.ZERO, Map.of(), true, null, false);
        }

        /** Un código con un cuerpo y su Content-Type (null, sin la cabecera). */
        public static Reply body(int status, String contentType, String body) {
            return new Reply(status, Duration.ZERO,
                    contentType == null ? Map.of() : Map.of("Content-Type", contentType), false, body, false);
        }

        /** Envía las cabeceras de un JSON y se queda callado durante {@code silence} antes de enviar el cuerpo. */
        public static Reply stalledBody(int status, Duration silence) {
            return new Reply(status, silence, Map.of("Content-Type", "application/json"), false, "{}", true);
        }
    }

    /** Lo que llegó en una petición. */
    public record Received(String serviceKey, String requestId, String contentType, String body, long atNanos) {
    }

    private final HttpServer server;
    private final ConcurrentLinkedQueue<Reply> replies = new ConcurrentLinkedQueue<>();
    private final List<Received> received = new CopyOnWriteArrayList<>();
    private volatile Reply fallback = Reply.status(201);

    public FakeReceiver() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(Executors.newCachedThreadPool());
        server.createContext("/", this::handle);
        server.start();
    }

    public String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/internal/v1/events";
    }

    public void reply(Reply... next) {
        replies.addAll(List.of(next));
    }

    public void replyAlways(Reply reply) {
        fallback = reply;
    }

    public List<Received> received() {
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
        if (!reply.stallBody()) {
            pause(reply.delay());
        }
        if (reply.dropConnection()) {
            exchange.close();
            return;
        }
        reply.headers().forEach((name, value) -> exchange.getResponseHeaders().add(name, value));
        if (reply.body() == null) {
            exchange.sendResponseHeaders(reply.status(), -1);
            exchange.close();
            return;
        }
        byte[] bytes = reply.body().getBytes(StandardCharsets.UTF_8);
        // Sin cuerpo, -1; con cuerpo vacío, 0 sería "longitud desconocida" para el servidor del JDK
        exchange.sendResponseHeaders(reply.status(), bytes.length == 0 ? -1 : bytes.length);
        if (reply.stallBody()) {
            exchange.getResponseBody().flush();
            pause(reply.delay());
        }
        if (bytes.length > 0) {
            exchange.getResponseBody().write(bytes);
        }
        exchange.close();
    }

    private static void pause(Duration delay) {
        if (delay.isZero()) {
            return;
        }
        try {
            Thread.sleep(delay.toMillis());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
