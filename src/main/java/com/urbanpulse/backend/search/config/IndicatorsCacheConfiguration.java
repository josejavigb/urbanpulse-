package com.urbanpulse.backend.search.config;

import org.springframework.cache.annotation.EnableCaching;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;

/**
 * Activa la caché de los indicadores (ADR-0033). El orden hace que se mire antes de abrir la transacción: así quien
 * acierta, o espera el cálculo de otro, no ocupa una conexión.
 */
@Configuration(proxyBeanMethods = false)
@EnableCaching(order = Ordered.LOWEST_PRECEDENCE - 1)
public class IndicatorsCacheConfiguration {
}
