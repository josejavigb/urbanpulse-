package com.urbanpulse.externaldata.web;

import com.urbanpulse.externaldata.resolution.DistrictCatalogService;
import org.springframework.web.bind.annotation.*;

@RestController
@io.swagger.v3.oas.annotations.security.SecurityRequirement(name="serviceKey")
class DistrictCatalogController {
    private final DistrictCatalogService service;
    DistrictCatalogController(DistrictCatalogService service){this.service=service;}
    @GetMapping(value="/internal/v1/districts",produces="application/json")
    DistrictCatalogService.Page districts(
            @io.swagger.v3.oas.annotations.Parameter(schema=@io.swagger.v3.oas.annotations.media.Schema(type="integer",format="int32",minimum="1",maximum="100",defaultValue="100"))
            @RequestParam(defaultValue="100") int pageSize,@RequestParam(required=false) String pageToken){
        return service.page(pageSize,pageToken);
    }
}
