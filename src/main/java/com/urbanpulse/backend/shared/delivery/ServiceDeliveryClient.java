package com.urbanpulse.backend.shared.delivery;

/**
 * Entrega un evento a otro servicio por HTTP (ADR-0023, ADR-0025, spec shared/004). Lo llama el listener de cada dueño
 * desde el registro de eventos: si termina bien, la publicación se completa; si lanza, queda pendiente y el reenvío
 * periódico lo vuelve a intentar.
 */
public interface ServiceDeliveryClient {

    /**
     * Envía el sobre al destino ({@code audit}, {@code external-data}…).
     *
     * @return entregado (2xx) o rechazado de forma definitiva (400, 409, 422…), ya guardado en los eventos fallidos
     * @throws DeliveryUnavailableException si falla de forma transitoria tras sus reintentos, si la clave de servicio
     *                                      está mal (401/403), si el circuito está abierto o si el destino no está
     *                                      configurado
     */
    DeliveryResult deliver(String destination, EventEnvelope envelope);

    /**
     * Como {@link #deliver}, y además devuelve la respuesta del 2xx leída como {@code responseType} (spec shared/006).
     * La lectura ignora los campos que el tipo no tiene. Un 2xx con una respuesta vacía, que no es JSON, que no encaja con
     * el tipo o que pasa del tamaño máximo es un fallo definitivo: se guarda en los eventos fallidos con su código y no se
     * reintenta.
     *
     * @return entregada con la respuesta leída, o rechazada (definitivo o respuesta ilegible), ya guardada en los
     * eventos fallidos
     * @throws DeliveryUnavailableException en los mismos casos que {@link #deliver}
     */
    <T> DeliveryReply<T> deliverAndRead(String destination, EventEnvelope envelope, Class<T> responseType);
}
