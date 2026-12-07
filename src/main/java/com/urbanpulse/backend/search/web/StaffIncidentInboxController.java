package com.urbanpulse.backend.search.web;

import com.urbanpulse.backend.search.StaffIncidentInboxService;
import com.urbanpulse.backend.search.StaffIncidentSummary;
import com.urbanpulse.backend.shared.CursorPage;
import com.urbanpulse.backend.urbancontext.DistrictOption;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/search")
@SecurityRequirement(name = "bearerAuth")
public class StaffIncidentInboxController {

    private final StaffIncidentInboxService service;

    public StaffIncidentInboxController(StaffIncidentInboxService service) {
        this.service = service;
    }

    @GetMapping("/incidents")
    public CursorPage<StaffIncidentSummary> search(
            @Valid @ModelAttribute @ParameterObject StaffIncidentInboxQuery query) {
        return service.search(query.filters(), query.order(), query.pageSize(), query.pageToken());
    }

    @GetMapping("/districts")
    public List<DistrictOption> listDistricts() {
        return service.listDistricts();
    }
}
