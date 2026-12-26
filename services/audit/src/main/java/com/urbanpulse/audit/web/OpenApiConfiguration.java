package com.urbanpulse.audit.web;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.ComposedSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.servers.Server;
import java.util.List;
import java.util.Set;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Descripción común del contrato del servicio de auditoría. La ruta interna no usa token de usuario: pide la clave
 * de servicio en la cabecera X-Service-Key; las de lectura, el token. El servidor es relativo ("/")
 * para que el contrato no dependa del entorno en que se genera.
 */
@Configuration(proxyBeanMethods = false)
class OpenApiConfiguration {

    private static final String SERVICE_KEY_AUTH = "serviceKey";

    private static final String BEARER_AUTH = "bearerAuth";

    @Bean
    OpenAPI auditOpenApi() {
        return new OpenAPI()
                .info(new Info().title("UrbanPulse Audit Service").version("0.1.0"))
                .servers(List.of(new Server().url("/")))
                .components(new Components().addSecuritySchemes(SERVICE_KEY_AUTH, new SecurityScheme()
                        .type(SecurityScheme.Type.APIKEY)
                        .in(SecurityScheme.In.HEADER)
                        .name("X-Service-Key"))
                        .addSecuritySchemes(BEARER_AUTH, new SecurityScheme()
                                .type(SecurityScheme.Type.HTTP)
                                .scheme("bearer")
                                .bearerFormat("JWT")))
                .addSecurityItem(new SecurityRequirement().addList(SERVICE_KEY_AUTH));
    }

    // Lo común a todas las rutas de lectura, para no repetirlo en cada una: el token y sus errores
    @Bean
    OpenApiCustomizer readRoutes() {
        return api -> api.getPaths().forEach((path, item) -> {
            if (path.startsWith("/api/")) {
                item.readOperations().forEach(operation -> {
                    operation.setSecurity(List.of(new SecurityRequirement().addList(BEARER_AUTH)));
                    boolean paged = operation.getParameters().stream()
                            .anyMatch(parameter -> "pageToken".equals(parameter.getName()));
                    operation.getResponses()
                            .addApiResponse("400", response("Un valor que no se puede leer (MALFORMED_REQUEST"
                                    + (paged ? ", INVALID_PAGE_TOKEN)" : ")")))
                            .addApiResponse("401", response(
                                    "Sin token o con uno no válido (UNAUTHENTICATED, INVALID_TOKEN)"))
                            .addApiResponse("403", response("El rol no es AUDITOR ni ADMIN (FORBIDDEN)"))
                            .addApiResponse("422", response("Un valor que no vale (VALIDATION_ERROR)"));
                });
            }
        });
    }

    // En OpenAPI 3.1, un $ref que además puede ser nulo se escribe con anyOf
    @Bean
    OpenApiCustomizer nullableObjects() {
        return api -> {
            var event = api.getComponents().getSchemas().get("AuditEventResponse");
            if (event != null) {
                event.addProperty("actor", nullableRef("AuditEventActor"));
                event.addProperty("detail", nullableRef("AuditEventDetail"));
            }
        };
    }

    private static ApiResponse response(String description) {
        return new ApiResponse().description(description);
    }

    private static Schema<?> nullableRef(String name) {
        return new ComposedSchema().anyOf(List.of(
                new Schema<>().$ref("#/components/schemas/" + name), new Schema<>().types(Set.of("null"))));
    }
}
