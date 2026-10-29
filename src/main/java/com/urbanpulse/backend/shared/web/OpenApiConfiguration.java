package com.urbanpulse.backend.shared.web;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.servers.Server;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

/**
 * Descripción común del contrato de la API (ADR-0008, spec identity/007). Todos los endpoints piden el token JWT
 * (ADR-0001) salvo los que se declaran públicos con @SecurityRequirements: así un endpoint nuevo sale protegido en el
 * contrato aunque su autor no haga nada, y Swagger UI muestra el botón "Authorize". El servidor es relativo ("/"):
 * si springdoc lo dedujera de la petición, el contrato dependería del entorno en que se genera.
 */
@Configuration(proxyBeanMethods = false)
class OpenApiConfiguration {

    private static final String BEARER_AUTH = "bearerAuth";

    @Bean
    OpenAPI urbanPulseOpenApi() {
        return new OpenAPI()
                .info(new Info().title("UrbanPulse API").version("v1"))
                .servers(List.of(new Server().url("/")))
                .components(new Components().addSecuritySchemes(BEARER_AUTH, new SecurityScheme()
                        .type(SecurityScheme.Type.HTTP)
                        .scheme("bearer")
                        .bearerFormat("JWT")))
                .addSecurityItem(new SecurityRequirement().addList(BEARER_AUTH));
    }
}
