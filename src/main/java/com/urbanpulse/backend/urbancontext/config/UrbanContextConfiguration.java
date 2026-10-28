package com.urbanpulse.backend.urbancontext.config;

import org.springframework.context.annotation.*;
import org.springframework.scheduling.annotation.EnableScheduling;
import java.time.Clock;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
public class UrbanContextConfiguration {
    @Bean("urbanContextClock") public Clock urbanContextClock() { return Clock.systemUTC(); }
}
