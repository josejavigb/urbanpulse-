package com.urbanpulse.backend.search.web;

import com.urbanpulse.backend.search.IndicatorsResponse;
import com.urbanpulse.backend.search.IndicatorsService;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Indicadores del panel de operación (spec search/012; DD-006, 7.2). */
@RestController
@RequestMapping("/api/v1/search")
@SecurityRequirement(name = "bearerAuth")
public class IndicatorsController {

    private final IndicatorsService service;

    public IndicatorsController(IndicatorsService service) {
        this.service = service;
    }

    @GetMapping("/indicators")
    public IndicatorsResponse indicators(@Valid @ModelAttribute @ParameterObject IndicatorsQuery query) {
        return service.indicators(query.filters());
    }
}
