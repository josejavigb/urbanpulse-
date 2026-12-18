package com.urbanpulse.backend.shared.delivery;

/**
 * Cómo terminó una entrega que no lanzó excepción (spec shared/004, criterio 7): entregada (cualquier 2xx) o rechazada
 * de forma definitiva por el receptor y guardada en los eventos fallidos.
 *
 * @param delivered  true con un 2xx
 * @param statusCode el código de la respuesta
 */
public record DeliveryResult(boolean delivered, int statusCode) {
}
