package com.urbanpulse.backend.search.web;

import com.urbanpulse.backend.incidents.IncidentPriority;
import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.search.StaffInboxOrder;
import com.urbanpulse.backend.search.StaffIncidentInboxFilters;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDate;
import java.util.Set;

record StaffIncidentInboxQuery(
        Set<IncidentStatus> statuses,
        @Positive Long categoryId,
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate createdFrom,
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate createdTo,
        IncidentPriority priority,
        @Size(max = 200) String districtId,
        @Positive Long departmentId,
        StaffInboxOrder order,
        @Schema(defaultValue = "20") @Min(1) @Max(100) Integer pageSize,
        String pageToken
) {
    StaffIncidentInboxQuery {
        if (pageSize == null) {
            pageSize = 20;
        }
    }

    @AssertTrue(message = "createdFrom no puede ser posterior a createdTo")
    boolean isCreatedFromNotAfterCreatedTo() {
        return createdFrom == null || createdTo == null || !createdFrom.isAfter(createdTo);
    }

    StaffIncidentInboxFilters filters() {
        return new StaffIncidentInboxFilters(
                statuses, categoryId, createdFrom, createdTo, priority, districtId, departmentId);
    }
}
