package com.urbanpulse.backend.urbancontext;

import com.urbanpulse.backend.identity.*;
import com.urbanpulse.backend.shared.AuditableAction;
import com.urbanpulse.backend.shared.geo.GeoPoint;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import java.time.*;
import java.util.List;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class UrbanContextOperatorServiceTest {
    private final CurrentUserService users = mock(CurrentUserService.class);
    private final UrbanContextService contexts = mock(UrbanContextService.class);
    private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    private final Instant now = Instant.parse("2026-10-29T10:00:00Z");
    private final UrbanContextResponse.AssetSelection choice =
            new UrbanContextResponse.AssetSelection("stop-1", UrbanSource.BUS_STOPS);
    private UrbanContextOperatorService service;

    @BeforeEach void setup() {
        service = new UrbanContextOperatorService(users, contexts, events, Clock.fixed(now, ZoneOffset.UTC));
    }

    @Test void find_checksCommonRoleBeforeReadingAndDoesNotAudit() {
        when(contexts.findByIncidentId(42L)).thenReturn(snapshot(null));
        assertThat(service.findByIncidentId(42L).incidentId()).isEqualTo(42L);
        var order = inOrder(users, contexts);
        order.verify(users).requireAnyRole(Role.OPERATOR);
        order.verify(contexts).findByIncidentId(42L);
        verifyNoInteractions(events);
    }

    @ParameterizedTest @ValueSource(strings = {"find", "select"})
    void action_forbidden_doesNotReadWriteOrPublish(String action) {
        doThrow(new ForbiddenException()).when(users).requireAnyRole(Role.OPERATOR);
        assertThatThrownBy(() -> {
            if (action.equals("find")) service.findByIncidentId(42L);
            else service.selectAsset(42L, choice);
        }).isInstanceOf(ForbiddenException.class);
        verify(users).requireAnyRole(Role.OPERATOR);
        verifyNoInteractions(contexts, events);
    }

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void select_changed_publishesCommonAuditAndReadsActorOnce(boolean hasUuid) {
        var uuid = hasUuid ? java.util.UUID.randomUUID() : null;
        when(contexts.incidentUuidForAudit(42L)).thenReturn(uuid);
        when(contexts.findByIncidentId(42L)).thenReturn(snapshot(null));
        when(contexts.selectAsset(42L, choice)).thenReturn(snapshot(choice));
        when(users.currentUserId()).thenReturn(7L);
        assertThat(service.selectAsset(42L, choice).selectedAsset()).isEqualTo(choice);
        var order = inOrder(users, contexts, events);
        order.verify(users).requireAnyRole(Role.OPERATOR);
        order.verify(users).currentUserId();
        order.verify(contexts).findByIncidentId(42L);
        order.verify(contexts).selectAsset(42L, choice);
        var captured = ArgumentCaptor.forClass(AuditableAction.class);
        order.verify(events).publishEvent(captured.capture());
        assertThat(captured.getValue().action()).isEqualTo("URBAN_CONTEXT_ASSET_SELECTED");
        assertThat(captured.getValue().resourceType()).isEqualTo("INCIDENT");
        assertThat(captured.getValue().resourceId()).isEqualTo(42L);
        assertThat(captured.getValue().actorId()).isEqualTo(7L);
        assertThat(captured.getValue().occurredAt()).isEqualTo(now);
        assertThat(captured.getValue().detail()).contains("BUS_STOPS", "stop-1");
        assertThat(captured.getValue().incidentUuid()).isEqualTo(uuid);
        verify(users, times(1)).currentUserId();
    }

    @Test void select_unchanged_doesNotPublishDuplicateAudit() {
        when(contexts.findByIncidentId(42L)).thenReturn(snapshot(choice));
        when(contexts.selectAsset(42L, choice)).thenReturn(snapshot(choice));
        service.selectAsset(42L, choice);
        verify(users).requireAnyRole(Role.OPERATOR);
        verify(users).currentUserId();
        verifyNoInteractions(events);
        verify(contexts, never()).incidentUuidForAudit(any());
    }

    @Test @org.junit.jupiter.api.Tag("regression")
    void select_identityFails_doesNotReadWriteOrPublish() {
        when(users.currentUserId()).thenThrow(new UnauthenticatedException());
        assertThatThrownBy(() -> service.selectAsset(42L, choice))
                .isInstanceOf(UnauthenticatedException.class);
        var order = inOrder(users);
        order.verify(users).requireAnyRole(Role.OPERATOR);
        order.verify(users).currentUserId();
        verifyNoInteractions(contexts, events);
    }

    @Test void select_invalidCandidate_doesNotPublishAudit() {
        when(contexts.findByIncidentId(42L)).thenReturn(snapshot(null));
        when(contexts.selectAsset(42L, choice)).thenThrow(new InvalidUrbanAssetException());
        assertThatThrownBy(() -> service.selectAsset(42L, choice)).isInstanceOf(InvalidUrbanAssetException.class);
        verifyNoInteractions(events);
    }

    private UrbanContextResponse snapshot(UrbanContextResponse.AssetSelection selected) {
        return new UrbanContextResponse(42L, new GeoPoint(36.7213, -4.4214), now, now,
                ContextQuality.UNAVAILABLE, List.of(), List.of(), List.of(), List.of(), selected, 100);
    }
}
