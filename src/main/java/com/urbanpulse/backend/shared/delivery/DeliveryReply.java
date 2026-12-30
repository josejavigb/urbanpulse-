package com.urbanpulse.backend.shared.delivery;

/**
 * Cómo terminó una entrega que lee la respuesta (spec shared/006) y no lanzó excepción.
 *
 * @param delivered  true con un 2xx cuya respuesta se ha podido leer, que va en {@code body}; false con un rechazo
 *                   definitivo o con una respuesta ilegible, ya guardados en los eventos fallidos
 * @param statusCode el código de la respuesta
 * @param body       la respuesta leída; null si {@code delivered} es false
 * @param <T>        el tipo de la respuesta
 */
public record DeliveryReply<T>(boolean delivered, int statusCode, T body) {
}
