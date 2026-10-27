package com.urbanpulse.backend.urbancontext.config;

import io.swagger.v3.oas.models.media.ComposedSchema;
import io.swagger.v3.oas.models.media.Schema;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import java.util.List;

@Configuration(proxyBeanMethods = false)
public class UrbanContextOpenApiConfiguration {
    @Bean
    OpenApiCustomizer urbanContextNullableSelection() {
        return api -> {
            if (api.getComponents() == null || api.getComponents().getSchemas() == null) { return; }
            var context = api.getComponents().getSchemas().get("UrbanContextResponse");
            if (context == null || context.getProperties() == null) { return; }
            // En OpenAPI 3.1, $ref junto a type=null no expresa una unión: usar anyOf.
            var selection = new ComposedSchema();
            selection.setAnyOf(List.of(new Schema<>().$ref("#/components/schemas/AssetSelection"),
                    new Schema<>().types(java.util.Set.of("null"))));
            context.addProperty("selectedAsset", selection);
        };
    }
}
