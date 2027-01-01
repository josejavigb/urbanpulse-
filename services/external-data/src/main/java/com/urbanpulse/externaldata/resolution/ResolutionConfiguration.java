package com.urbanpulse.externaldata.resolution;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class ResolutionConfiguration {
    @Bean Clock resolutionClock() { return Clock.systemUTC(); }
}
