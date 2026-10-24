package com.urbanpulse.backend.incidents;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

/**
 * Se lanza cuando no existe una incidencia con el id pedido.
 */
// Provisional: el 404 lo fija @ResponseStatus hasta que P1 añada el manejador ProblemDetail
// (shared/error); entonces se retira la anotación y el manejador usa code().
@ResponseStatus(HttpStatus.NOT_FOUND)
public class IncidentNotFoundException extends RuntimeException {

    private static final String CODE = "INCIDENT_NOT_FOUND";

    public IncidentNotFoundException(Long id) {
        super("No existe la incidencia " + id);
    }

    public String code() {
        return CODE;
    }
}
