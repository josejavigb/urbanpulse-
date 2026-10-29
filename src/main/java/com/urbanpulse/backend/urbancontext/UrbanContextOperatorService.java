package com.urbanpulse.backend.urbancontext;

import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.shared.AuditableAction;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Clock;
import java.util.Objects;

/** Acciones del operador; el enriquecimiento por eventos no exige una sesión HTTP. */
@Service
public class UrbanContextOperatorService {
    private final CurrentUserService users;
    private final UrbanContextService contexts;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    public UrbanContextOperatorService(CurrentUserService users, UrbanContextService contexts,
            ApplicationEventPublisher events, @Qualifier("urbanContextClock") Clock clock) {
        this.users = users;
        this.contexts = contexts;
        this.events = events;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public UrbanContextResponse findByIncidentId(Long incidentId) {
        users.requireAnyRole(Role.OPERATOR);
        return contexts.findByIncidentId(incidentId);
    }

    @Transactional
    public UrbanContextResponse selectAsset(Long incidentId, UrbanContextResponse.AssetSelection selection) {
        users.requireAnyRole(Role.OPERATOR);
        var previous = contexts.findByIncidentId(incidentId).selectedAsset();
        var confirmed = contexts.selectAsset(incidentId, selection);
        if (!Objects.equals(previous, confirmed.selectedAsset())) {
            Long actorId = users.currentUserId();
            var chosen = confirmed.selectedAsset();
            events.publishEvent(AuditableAction.of(actorId, "URBAN_CONTEXT_ASSET_SELECTED", "URBAN_CONTEXT",
                    incidentId, "Activo asociado: " + chosen.source() + " / " + chosen.externalId(), clock.instant()));
        }
        return confirmed;
    }
}
