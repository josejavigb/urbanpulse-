package com.urbanpulse.backend.identity.audit;

import com.urbanpulse.backend.shared.AuditableAction;
import com.urbanpulse.backend.shared.delivery.ServiceDeliveryClient;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Envía cada AuditableAction al servicio de auditoría por el canal común (spec lifecycle/022), solo en modo remote.
 * Sin transacción propia, para no retener una conexión de la base de datos mientras responde el servicio. Si la entrega
 * lanza, la publicación queda pendiente en el registro de eventos y se reenvía.
 */
@Component
@ConditionalOnProperty(name = "urbanpulse.audit.mode", havingValue = "remote")
class AuditDeliveryListener {

    private static final String DESTINATION = "audit";

    private final AuditEnvelopeFactory factory;
    private final ServiceDeliveryClient client;

    AuditDeliveryListener(AuditEnvelopeFactory factory, ServiceDeliveryClient client) {
        this.factory = factory;
        this.client = client;
    }

    @Async
    @TransactionalEventListener
    void on(AuditableAction event) {
        client.deliver(DESTINATION, factory.toEnvelope(event));
    }
}
