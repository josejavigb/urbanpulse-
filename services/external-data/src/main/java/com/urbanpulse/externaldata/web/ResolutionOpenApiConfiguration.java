package com.urbanpulse.externaldata.web;

import io.swagger.v3.oas.annotations.enums.SecuritySchemeIn;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods=false)
@SecurityScheme(name="serviceKey",type=SecuritySchemeType.APIKEY,in=SecuritySchemeIn.HEADER,paramName="X-Service-Key")
class ResolutionOpenApiConfiguration { }
