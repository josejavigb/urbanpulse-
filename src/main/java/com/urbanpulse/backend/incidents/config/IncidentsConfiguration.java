package com.urbanpulse.backend.incidents.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.time.Clock;

/**
 * Configuracion propia de incidents (spec incidents/016, T8). El reloj solo se inyecta con
 * {@code @Qualifier("incidentsClock")}: con dos relojes sin calificador, el registro de eventos de Spring Modulith no
 * sabria cual usar y la aplicacion no arrancaria. Activa las tareas programadas, como la conciliacion de adjuntos.
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
public class IncidentsConfiguration {

    /** Reloj de las reservas de subida de adjuntos. */
    @Bean(name = "incidentsClock", defaultCandidate = false)
    public Clock incidentsClock() {
        return Clock.systemUTC();
    }
}
