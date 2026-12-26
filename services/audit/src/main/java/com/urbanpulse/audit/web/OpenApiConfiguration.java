package com.urbanpulse.audit.web;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.servers.Server;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Descripción común del contrato del servicio de auditoría. La ruta interna no usa token de usuario: pide la clave
 * de servicio en la cabecera X-Service-Key. El servidor es relativo ("/") para que el contrato no dependa del
 * entorno en que se genera.
 */
@Configuration(proxyBeanMethods = false)
class OpenApiConfiguration {

    private static final String SERVICE_KEY_AUTH = "serviceKey";

    @Bean
    OpenAPI auditOpenApi() {
        return new OpenAPI()
                .info(new Info().title("UrbanPulse Audit Service").version("0.1.0"))
                .servers(List.of(new Server().url("/")))
                .components(new Components().addSecuritySchemes(SERVICE_KEY_AUTH, new SecurityScheme()
                        .type(SecurityScheme.Type.APIKEY)
                        .in(SecurityScheme.In.HEADER)
                        .name("X-Service-Key")))
                .addSecurityItem(new SecurityRequirement().addList(SERVICE_KEY_AUTH));
    }
}
