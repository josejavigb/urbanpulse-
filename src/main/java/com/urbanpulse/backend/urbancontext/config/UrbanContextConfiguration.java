package com.urbanpulse.backend.urbancontext.config;

import org.springframework.context.annotation.*;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.EnableAsync;
import java.time.Clock;

@Configuration(proxyBeanMethods = false)
@PropertySource("classpath:urbancontext-events.properties")
@EnableScheduling
@EnableAsync
public class UrbanContextConfiguration {
    @Bean("urbanContextClock") public Clock urbanContextClock() { return Clock.systemUTC(); }
}
