package com.urbanpulse.backend.shared.delivery;

import com.urbanpulse.backend.shared.DomainException;
import org.springframework.http.HttpStatus;

/**
 * La entrega no se pudo hacer ahora (spec shared/004, criterio 7): el receptor falla de forma transitoria, la clave de
 * servicio está mal, el Circuit Breaker está abierto o el destino no está configurado. En un listener, deja la
 * publicación pendiente para el reenvío; en una petición, responde 503 DELIVERY_UNAVAILABLE. El mensaje nunca lleva la
 * clave de servicio ni datos del evento.
 */
public class DeliveryUnavailableException extends DomainException {

    public DeliveryUnavailableException(String message) {
        super(HttpStatus.SERVICE_UNAVAILABLE, "DELIVERY_UNAVAILABLE", message);
    }
}
