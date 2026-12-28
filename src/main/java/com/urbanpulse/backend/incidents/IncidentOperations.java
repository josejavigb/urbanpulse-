package com.urbanpulse.backend.incidents;

import com.urbanpulse.backend.incidents.domain.IncidentOperation;
import com.urbanpulse.backend.incidents.domain.IncidentOperationRepository;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Idempotencia de unir y separar (spec incidents/018, ADR-0026): por cada (usuario, operación, clave), la operación se
 * ejecuta una sola vez y las repeticiones devuelven el resultado guardado. La clave no caduca.
 */
@Component
class IncidentOperations {

    private final IncidentOperationRepository operations;
    private final JsonMapper json;
    private final Clock clock;

    IncidentOperations(IncidentOperationRepository operations, JsonMapper json,
                       @Qualifier("incidentsClock") Clock clock) {
        this.operations = operations;
        this.json = json;
        this.clock = clock;
    }

    /**
     * Ejecuta action, o devuelve lo que dio la primera vez. Va en la transacción de la operación: si action falla, no
     * queda ni la clave.
     *
     * @param request los datos de la petición, en orden: con la misma clave tienen que ser los mismos
     * @throws IdempotencyKeyReusedException si la clave ya se usó con otros datos
     * @throws IdempotencyKeyInProgressException si la primera petición con la clave sigue en curso
     */
    @Transactional(propagation = Propagation.MANDATORY)
    <T> T once(Long actorId, IncidentOperation.Type operation, UUID key, List<?> request, Class<T> resultType,
               Supplier<T> action) {
        if (!operations.tryLock(actorId + ":" + operation + ":" + key)) {
            throw IdempotencyKeyInProgressException.forOperation(key);
        }
        String requestSha256 = PreparedUpload.sha256Of(
                json.writeValueAsString(request).getBytes(StandardCharsets.UTF_8));
        Optional<IncidentOperation> done =
                operations.findByActorIdAndOperationAndIdempotencyKey(actorId, operation, key);
        if (done.isPresent()) {
            if (!done.get().getRequestSha256().equals(requestSha256)) {
                throw IdempotencyKeyReusedException.forOperation(key);
            }
            return json.readValue(done.get().getResult(), resultType);
        }
        T result = action.get();
        operations.save(new IncidentOperation(key, actorId, operation, requestSha256,
                json.writeValueAsString(result), clock.instant()));
        return result;
    }
}
