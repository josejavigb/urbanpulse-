package com.urbanpulse.backend.search;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.search.domain.IncidentFactWriter;
import com.urbanpulse.backend.search.domain.IndicatorsRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Con la caché apagada, el panel responde igual y cada petición se calcula (spec search/015, criterio 8). */
@SpringBootTest(properties = "spring.cache.type=none")
@Import(TestcontainersConfiguration.class)
class IndicatorsCacheDisabledIntegrationTest {

    @MockitoBean
    private CurrentUserService currentUserService;

    @MockitoSpyBean
    private IndicatorsRepository repository;

    @Autowired
    private IncidentFactWriter writer;

    @Autowired
    private IndicatorsService service;

    @Test
    void withTheCacheOff_theAnswerIsTheSameAndEachRequestIsCalculated() {
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(Role.OPERATOR));
        writer.created(984_001, 1L, Instant.parse("2015-03-05T10:00:00Z"));
        IndicatorsFilters march = new IndicatorsFilters(LocalDate.of(2015, 3, 1), LocalDate.of(2015, 3, 31), null, null,
                null, null, null, null);

        IndicatorsResponse first = service.indicators(march);
        IndicatorsResponse second = service.indicators(march);

        assertThat(first.totals()).isEqualTo(new IndicatorsResponse.Totals(1, 1, 1, 0, 0, 0, 0));
        assertThat(first.byCategory()).isEqualTo(List.of(new IndicatorsResponse.CategoryCount(1L, 1)));
        assertThat(second).isEqualTo(first);
        verify(repository, times(2)).totals(any());
    }
}
