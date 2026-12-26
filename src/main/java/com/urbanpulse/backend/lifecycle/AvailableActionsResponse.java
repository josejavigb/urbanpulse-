package com.urbanpulse.backend.lifecycle;

import java.util.List;

/**
 * Lo que puede hacer quien mira en una incidencia (spec lifecycle/023): sus acciones y si puede comentar y adjuntar.
 */
public record AvailableActionsResponse(List<LifecycleAction> actions, boolean canContribute) {
}
