package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.shared.DomainException;
import org.springframework.http.HttpStatus;

/**
 * Se lanza cuando el usuario actual no tiene una notificación con el id pedido: no existe o es de otra persona, igual
 * en los dos casos (spec lifecycle/003, criterio 7).
 */
public class NotificationNotFoundException extends DomainException {

    public NotificationNotFoundException(Long id) {
        super(HttpStatus.NOT_FOUND, "NOTIFICATION_NOT_FOUND", "No existe la notificación " + id);
    }
}
