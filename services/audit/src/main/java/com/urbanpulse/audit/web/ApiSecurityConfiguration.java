package com.urbanpulse.audit.web;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Toda ruta bajo /api nace protegida. El interceptor usa la ruta que resuelve Spring, así que no se salta
 * escribiéndola de otra forma. Importa lo que necesita para que los tests web lo tengan también.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(JwtPublicKeyProperties.class)
@Import({AccessTokenVerifier.class, AuditReaderInterceptor.class})
class ApiSecurityConfiguration implements WebMvcConfigurer {

    private final AuditReaderInterceptor interceptor;

    ApiSecurityConfiguration(AuditReaderInterceptor interceptor) {
        this.interceptor = interceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(interceptor).addPathPatterns("/api/**");
    }
}
