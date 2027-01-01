package com.urbanpulse.audit.query;

import org.springframework.cache.annotation.EnableCaching;
import org.springframework.context.annotation.Configuration;

/** Activa la caché (ADR-0032). Va aparte de la aplicación para que los tests web no la carguen. */
@Configuration(proxyBeanMethods = false)
@EnableCaching
class CacheConfiguration {
}
