package com.urbanpulse.backend.urbancontext;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.urbanpulse.backend.shared.delivery.*;
import com.urbanpulse.backend.urbancontext.remote.*;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

class ContextDeliveryListenerTest {
    @Test @Tag("regression") void deliveredButInvalidPhotoCompletesWithoutRetryingOrWriting() {
        var client=mock(ServiceDeliveryClient.class);var writer=mock(ContextSnapshotWriter.class);
        var meters=new SimpleMeterRegistry();
        var listener=new ContextDeliveryListener(client,writer,meters);
        var event=new ContextResolutionRequested(UUID.randomUUID(),42L,UUID.randomUUID(),36.72,-4.42,Instant.now());
        when(client.deliverAndRead(eq("external-data"),any(),eq(ContextResolutionReply.class)))
                .thenReturn(new DeliveryReply<>(true,200,null));
        assertThatCode(()->listener.on(event)).doesNotThrowAnyException();verifyNoInteractions(writer);
        assertThat(meters.get("urbancontext.delivery").tag("outcome","invalid").counter().count()).isEqualTo(1);
    }
    @Test void transientFailureRemainsRetryableWithSameEventId() {
        var client=mock(ServiceDeliveryClient.class);var writer=mock(ContextSnapshotWriter.class);
        var listener=new ContextDeliveryListener(client,writer,new SimpleMeterRegistry());
        var event=new ContextResolutionRequested(UUID.randomUUID(),42L,UUID.randomUUID(),36.72,-4.42,Instant.now());
        when(client.deliverAndRead(eq("external-data"),any(),eq(ContextResolutionReply.class)))
                .thenThrow(new IllegalStateException("transient"));
        assertThatThrownBy(()->listener.on(event)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(()->listener.on(event)).isInstanceOf(IllegalStateException.class);
        var captor=org.mockito.ArgumentCaptor.forClass(EventEnvelope.class);
        verify(client,times(2)).deliverAndRead(eq("external-data"),captor.capture(),eq(ContextResolutionReply.class));
        assertThat(captor.getAllValues()).extracting(EventEnvelope::eventId).containsOnly(event.eventId());
        assertThat(captor.getValue().actor()).isNull();
        assertThat(captor.getValue().data()).containsOnlyKeys("latitude","longitude","reportedAt");
    }
}
