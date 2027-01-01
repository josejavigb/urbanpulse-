package com.urbanpulse.backend.urbancontext.remote;

import com.urbanpulse.backend.shared.delivery.*;
import com.urbanpulse.backend.urbancontext.UrbanContextResponse;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.Map;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/** Sin transacción durante HTTP. Solo completa después del commit corto de la foto. */
@Component
@ConditionalOnProperty(name="urbanpulse.context.mode",havingValue="remote")
public class ContextDeliveryListener {
    private final ServiceDeliveryClient client;
    private final ContextSnapshotWriter writer;
    private final MeterRegistry meters;
    public ContextDeliveryListener(ServiceDeliveryClient client,ContextSnapshotWriter writer,MeterRegistry meters) {
        this.client=client;this.writer=writer;this.meters=meters;
    }
    @Async @TransactionalEventListener
    public void on(ContextResolutionRequested event) {
        var envelope=new EventEnvelope(event.eventId(),"INCIDENT_CREATED",1,event.reportedAt(),event.incidentUuid(),null,
                Map.of("latitude",event.latitude(),"longitude",event.longitude(),"reportedAt",event.reportedAt().toString()));
        var reply=client.deliverAndRead("external-data",envelope,ContextResolutionReply.class);
        if(!reply.delivered()){count("rejected");return;}
        UrbanContextResponse photo;
        try {
            if(reply.body()==null)throw new IllegalArgumentException("Missing context response");
            photo=reply.body().snapshot(event);
        } catch(IllegalArgumentException|NullPointerException e) {
            // Una entrega aceptada con DTO inválido no vuelve a publicarse cada 15s.
            org.slf4j.LoggerFactory.getLogger(getClass()).warn("Context response unavailable: {}",e.getClass().getName());
            count("invalid");return;
        }
        writer.save(event,photo);count("stored");
    }
    private void count(String outcome){meters.counter("urbancontext.delivery","outcome",outcome).increment();}
}
