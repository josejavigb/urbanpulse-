package com.urbanpulse.backend.lifecycle.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.time.Clock;

/**
 * Configuración propia de lifecycle: activa la planificación y los listeners asíncronos y declara su reloj sin
 * depender de urbancontext (spec 006, decisión 7). El reloj solo se inyecta con @Qualifier("lifecycleClock"): con
 * dos relojes sin calificador, el registro de eventos de Spring Modulith no sabría cuál usar y la aplicación no
 * arrancaría.
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@EnableAsync
public class LifecycleConfiguration {

    /** Reloj de lifecycle para el cierre automático por plazo. */
    @Bean(name = "lifecycleClock", defaultCandidate = false)
    public Clock lifecycleClock() {
        return Clock.systemUTC();
    }
}
