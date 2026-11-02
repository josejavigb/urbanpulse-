package com.urbanpulse.backend.search;

import com.urbanpulse.backend.incidents.IncidentPriority;
import com.urbanpulse.backend.incidents.IncidentStatus;

import java.time.LocalDate;
import java.util.Set;

public record StaffIncidentInboxFilters(
        Set<IncidentStatus> statuses,
        Long categoryId,
        LocalDate createdFrom,
        LocalDate createdTo,
        IncidentPriority priority,
        String districtId,
        Long departmentId
) {
    public StaffIncidentInboxFilters {
        statuses = statuses == null ? null : Set.copyOf(statuses);
    }
}
