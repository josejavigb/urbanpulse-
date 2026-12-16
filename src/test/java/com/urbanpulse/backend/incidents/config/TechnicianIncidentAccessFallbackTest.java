package com.urbanpulse.backend.incidents.config;

import com.urbanpulse.backend.incidents.TechnicianIncidentAccess;
import com.urbanpulse.backend.incidents.domain.ClosedTechnicianIncidentAccess;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;

import java.util.Collection;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * El bean por defecto solo se usa si no hay otro, sea cual sea el orden de registro: la implementación de lifecycle
 * lo sustituye sin ambigüedad (spec incidents/011, criterio 7).
 */
class TechnicianIncidentAccessFallbackTest {

    private static final TechnicianIncidentAccess LIFECYCLE = new OpenAccess();

    @Test
    void withoutOtherImplementation_injectsClosedAccess() {
        new ApplicationContextRunner()
                .withUserConfiguration(IncidentsConfiguration.class)
                .run(context -> assertThat(context.getBean(TechnicianIncidentAccess.class))
                        .isInstanceOf(ClosedTechnicianIncidentAccess.class));
    }

    @Test
    void withOtherImplementationRegisteredBefore_injectsThatOne() {
        new ApplicationContextRunner()
                .withBean(TechnicianIncidentAccess.class, () -> LIFECYCLE)
                .withUserConfiguration(IncidentsConfiguration.class)
                .run(context -> assertThat(context.getBean(TechnicianIncidentAccess.class)).isSameAs(LIFECYCLE));
    }

    @Test
    void withOtherImplementationRegisteredAfter_injectsThatOne() {
        new ApplicationContextRunner()
                .withUserConfiguration(IncidentsConfiguration.class, LifecycleAccessConfiguration.class)
                .run(context -> assertThat(context.getBean(TechnicianIncidentAccess.class)).isSameAs(LIFECYCLE));
    }

    static class LifecycleAccessConfiguration {
        @Bean
        TechnicianIncidentAccess lifecycleAccess() {
            return LIFECYCLE;
        }
    }

    private static final class OpenAccess implements TechnicianIncidentAccess {
        @Override
        public boolean canSee(Long technicianId, Long incidentId) {
            return true;
        }

        @Override
        public Set<Long> visibleAmong(Long technicianId, Collection<Long> incidentIds) {
            return Set.copyOf(incidentIds);
        }

        @Override
        public boolean canContribute(Long technicianId, Long incidentId) {
            return true;
        }
    }
}
