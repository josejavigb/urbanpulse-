package com.urbanpulse.backend.identity.admin;

import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.FailedEventNotFoundException;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.shared.AuditableAction;
import com.urbanpulse.backend.shared.CursorPage;
import com.urbanpulse.backend.shared.delivery.DeliveryResult;
import com.urbanpulse.backend.shared.delivery.EventEnvelope;
import com.urbanpulse.backend.shared.delivery.FailedEvents;
import com.urbanpulse.backend.shared.delivery.FailedEvents.FailedEvent;
import com.urbanpulse.backend.shared.delivery.ServiceDeliveryClient;
import java.time.Instant;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Consulta y reenvío de los eventos que un servicio rechazó (spec shared/004, criterios 13 a 16), solo para el ADMIN.
 * Está en identity porque exige el rol con CurrentUserService, que shared no puede usar.
 */
@Service
public class FailedEventAdminService {

    static final String RESENT = "FAILED_EVENT_RESENT";

    private final CurrentUserService currentUserService;
    private final FailedEvents failedEvents;
    private final ServiceDeliveryClient client;
    private final ApplicationEventPublisher events;
    private final TransactionTemplate transaction;

    FailedEventAdminService(CurrentUserService currentUserService, FailedEvents failedEvents,
                            ServiceDeliveryClient client, ApplicationEventPublisher events,
                            PlatformTransactionManager transactions) {
        this.currentUserService = currentUserService;
        this.failedEvents = failedEvents;
        this.client = client;
        this.events = events;
        this.transaction = new TransactionTemplate(transactions);
    }

    public CursorPage<FailedEvent> page(String pageToken, int pageSize) {
        currentUserService.requireAnyRole(Role.ADMIN);
        return failedEvents.page(pageToken, pageSize);
    }

    /**
     * Vuelve a enviar el evento. Si el receptor lo acepta, se borra; si lo vuelve a rechazar, el cliente actualiza su
     * código y su fecha. Las dos cosas cambian algo y se auditan, sin el sobre. Si la entrega no se puede hacer ahora,
     * lanza DeliveryUnavailableException (503) y nada cambia. La entrega (hasta 15 s) va fuera de cualquier
     * transacción, para no tener una conexión a la base de datos esperando; el borrado y la auditoría van después en
     * una corta, porque AuditableAction solo se guarda si se publica dentro de una.
     */
    public DeliveryResult resend(String destination, UUID eventId) {
        Long actorId = currentUserService.currentUserId();
        currentUserService.requireAnyRole(Role.ADMIN);
        EventEnvelope envelope = failedEvents.envelopeOf(destination, eventId)
                .orElseThrow(FailedEventNotFoundException::new);
        DeliveryResult result = client.deliver(destination, envelope);
        transaction.executeWithoutResult(status -> {
            if (result.delivered()) {
                failedEvents.delete(destination, eventId);
            }
            events.publishEvent(AuditableAction.of(actorId, RESENT, "FAILED_EVENT", null,
                    "destino=" + destination + ", eventId=" + eventId + ", type=" + envelope.type() + ", resultado="
                            + (result.delivered() ? "entregado" : "rechazado de nuevo") + " (" + result.statusCode()
                            + ")", Instant.now()));
        });
        return result;
    }
}
