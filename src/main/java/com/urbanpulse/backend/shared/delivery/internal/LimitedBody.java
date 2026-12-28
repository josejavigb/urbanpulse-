package com.urbanpulse.backend.shared.delivery.internal;

import java.io.ByteArrayOutputStream;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Flow;

/**
 * Lee el cuerpo de una respuesta hasta un máximo de bytes (spec shared/006, criterio 3). En cuanto se pasa, deja de
 * leer y lo marca como demasiado grande, sin guardar en memoria lo que sobra.
 */
final class LimitedBody implements HttpResponse.BodySubscriber<LimitedBody.Body> {

    /**
     * El cuerpo leído.
     *
     * @param bytes    lo leído; vacío si {@code tooLarge}
     * @param tooLarge true si pasaba del máximo
     */
    record Body(byte[] bytes, boolean tooLarge) {

        int size() {
            return bytes.length;
        }
    }

    private final int maxBytes;
    private final ByteArrayOutputStream read = new ByteArrayOutputStream();
    private final CompletableFuture<Body> result = new CompletableFuture<>();
    private Flow.Subscription subscription;

    LimitedBody(int maxBytes) {
        this.maxBytes = maxBytes;
    }

    /**
     * Para las respuestas que no son 2xx: no lee el cuerpo y termina en cuanto llegan las cabeceras, así que un cuerpo
     * lento no cambia la decisión, que se toma con el código (spec shared/006, criterios 5 y 6).
     */
    static HttpResponse.BodySubscriber<Body> skipped() {
        return new HttpResponse.BodySubscriber<>() {

            @Override
            public CompletionStage<Body> getBody() {
                return CompletableFuture.completedFuture(null);
            }

            @Override
            public void onSubscribe(Flow.Subscription subscription) {
                subscription.cancel();
            }

            @Override
            public void onNext(List<ByteBuffer> items) {
                // nada que leer
            }

            @Override
            public void onError(Throwable failure) {
                // ya está terminado
            }

            @Override
            public void onComplete() {
                // ya está terminado
            }
        };
    }

    @Override
    public CompletionStage<Body> getBody() {
        return result;
    }

    @Override
    public void onSubscribe(Flow.Subscription subscription) {
        this.subscription = subscription;
        subscription.request(Long.MAX_VALUE);
    }

    @Override
    public void onNext(List<ByteBuffer> items) {
        if (result.isDone()) {
            return;
        }
        for (ByteBuffer item : items) {
            int size = item.remaining();
            if (read.size() + (long) size > maxBytes) {
                result.complete(new Body(new byte[0], true));
                subscription.cancel();
                return;
            }
            byte[] bytes = new byte[size];
            item.get(bytes);
            read.write(bytes, 0, size);
        }
    }

    @Override
    public void onError(Throwable failure) {
        result.completeExceptionally(failure);
    }

    @Override
    public void onComplete() {
        result.complete(new Body(read.toByteArray(), false));
    }
}
