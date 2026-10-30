package com.urbanpulse.backend.lifecycle.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.time.Clock;

/**
 * Configuracion propia de lifecycle (spec 006, decision 7). @EnableScheduling y @EnableAsync ya estan en urbancontext;
 * se repiten aqui para no depender de P5 (Spring importa una sola vez la misma configuracion). El reloj tiene nombre
 * propio y solo se inyecta con @Qualifier("lifecycleClock"): quien pide un Clock sin calificador (el registro de
 * publicaciones de Spring Modulith) sigue recibiendo el de urbancontext.
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@EnableAsync
public class LifecycleConfiguration {

    @Bean(name = "lifecycleClock", defaultCandidate = false)
    public Clock lifecycleClock() {
        return Clock.systemUTC();
    }
}
