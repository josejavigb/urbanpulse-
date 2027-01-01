package com.urbanpulse.backend.search;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.incidents.IncidentNotMergeableException;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.incidents.LocationSource;
import com.urbanpulse.backend.incidents.ReportIncidentCommand;
import com.urbanpulse.backend.search.domain.CandidateStatus;
import com.urbanpulse.backend.search.domain.DuplicateCandidate;
import com.urbanpulse.backend.search.domain.DuplicateCandidateRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.when;

/**
 * Unir desde un candidato de punta a punta, con incidents de verdad (spec search/016). Sin @Transactional en la clase:
 * cada paso confirma su transacción y los listeners asíncronos llegan a ejecutarse.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class DuplicateMergeIntegrationTest {

    private static final AtomicLong NEXT_USER = new AtomicLong(7_900_000);

    @MockitoBean
    private CurrentUserService currentUserService;

    @Autowired
    private IncidentService incidentService;

    @Autowired
    private DuplicateSearchService searchService;

    @Autowired
    private DuplicateCandidateRepository candidates;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void mergeIntoTheHiddenDuplicate_keepsItOnTheMapAndClosesTheAbsorbedCandidates() {
        // given: A, B a ~20 m y C a ~20 m de A, sin categoría; la detección crea (A, B), (A, C) y (B, C)
        double lat = 36.6312, lon = -4.6312;
        long a = reported("Farola apagada", lat, lon);
        long b = reported("Farola apagada en la esquina", lat + 0.00018, lon);
        long c = reported("Farola sin luz", lat - 0.00018, lon);
        DuplicateCandidate ab = awaitCandidate(a, b);
        DuplicateCandidate ac = awaitCandidate(a, c);
        awaitCandidate(b, c);
        awaitFact(a);
        awaitFact(b);

        // and: el operador confirma (A, B), así que el mapa esconde B
        asOperator();
        searchService.confirm(ab.getId(), "Misma farola");
        assertThat(candidates.findConfirmedDuplicateIncidentIds()).contains(b);

        // when: une quedándose con B, la que el mapa escondía (criterios 1 y 7)
        UUID key = UUID.randomUUID();
        MergeCandidateResponse merged = searchService.merge(ab.getId(), b, "Misma farola", key);

        // then
        assertThat(merged.survivorIncidentId()).isEqualTo(b);
        assertThat(merged.absorbedIncidentId()).isEqualTo(a);
        assertThat(merged.reportCount()).isEqualTo(2);
        assertThat(merged.candidate().status()).isEqualTo(CandidateStatus.MERGED);
        assertThat(candidates.findConfirmedDuplicateIncidentIds()).doesNotContain(b);
        assertThat(mergedInto(a)).isEqualTo(b);

        // and: repetir con la misma clave da lo mismo sin unir otra vez (criterio 5)
        MergeCandidateResponse repeated = searchService.merge(ab.getId(), b, "Misma farola", key);
        assertThat(repeated.absorbedIncidentId()).isEqualTo(a);
        assertThat(repeated.reportCount()).isEqualTo(2);

        // and: con otra clave, el error de incidents llega tal cual y el candidato no cambia (criterio 4)
        assertThatThrownBy(() -> searchService.merge(ab.getId(), b, null, UUID.randomUUID()))
                .isInstanceOf(IncidentNotMergeableException.class);
        assertThat(candidates.findById(ab.getId())).get()
                .extracting(DuplicateCandidate::getStatus, DuplicateCandidate::getSurvivorIncidentId)
                .containsExactly(CandidateStatus.MERGED, b);

        // and: los candidatos abiertos con la absorbida se cierran y el panel la deja de contar (criterios 8 y 9)
        await().atMost(10, TimeUnit.SECONDS).untilAsserted(() -> {
            assertThat(candidates.findById(ac.getId())).get()
                    .extracting(DuplicateCandidate::getStatus).isEqualTo(CandidateStatus.OBSOLETE);
            assertThat(reportCount(a)).isEmpty();
            assertThat(reportCount(b)).contains(2);
        });

        // and: la auditoría dice qué incidencia se absorbió, una sola vez (spec lifecycle/030, criterio 1)
        await().atMost(10, TimeUnit.SECONDS).untilAsserted(() -> assertThat(jdbc.queryForList("""
                select related_incident_uuid from audit_logs where action = 'INCIDENT_MERGED' and incident_uuid = ?
                """, UUID.class, incidentService.uuidOf(b))).containsExactly(incidentService.uuidOf(a)));
    }

    @Test
    void split_countsTheNewIncidentAndDoesNotProposeTheOriginAgain() {
        // given: A y B unidas en A
        double lat = 36.6412, lon = -4.6412;
        long ana = NEXT_USER.incrementAndGet();
        long a = reported(ana, "Banco roto", lat, lon);
        long b = reported(NEXT_USER.incrementAndGet(), "Banco roto en la plaza", lat + 0.00018, lon);
        DuplicateCandidate ab = awaitCandidate(a, b);
        awaitFact(a);
        awaitFact(b);
        asOperator();
        searchService.merge(ab.getId(), a, null, UUID.randomUUID());
        await().atMost(10, TimeUnit.SECONDS).untilAsserted(() -> assertThat(reportCount(a)).contains(2));
        long reportOfB = jdbc.queryForObject(
                "select id from reports where incident_id = ? and reporter_id <> ?", Long.class, a, ana);

        // when: el operador separa el reporte de B
        long separated = incidentService.split(a, reportOfB, "No es el mismo banco", UUID.randomUUID()).newIncidentId();

        // then: la nueva cuenta en el panel, A vuelve a un reporte y no se propone unir A con la nueva (criterios 10 y 11)
        await().atMost(10, TimeUnit.SECONDS).untilAsserted(() -> {
            assertThat(reportCount(separated)).contains(1);
            assertThat(reportCount(a)).contains(1);
        });
        await().during(2, TimeUnit.SECONDS).atMost(5, TimeUnit.SECONDS).untilAsserted(() ->
                assertThat(candidates.findAll()).noneMatch(candidate ->
                        candidate.involves(separated) && candidate.involves(a)));
    }

    private long reported(String title, double lat, double lon) {
        return reported(NEXT_USER.incrementAndGet(), title, lat, lon);
    }

    private long reported(long citizen, String title, double lat, double lon) {
        when(currentUserService.currentUserId()).thenReturn(citizen);
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(Role.CITIZEN));
        return incidentService.create(new ReportIncidentCommand(title, null, null, lat, lon, LocationSource.GPS, 10.0)).id();
    }

    private void asOperator() {
        when(currentUserService.currentUserId()).thenReturn(NEXT_USER.incrementAndGet());
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(Role.OPERATOR));
    }

    private DuplicateCandidate awaitCandidate(long original, long duplicate) {
        return await().atMost(10, TimeUnit.SECONDS).until(() -> candidates.findAll().stream()
                        .filter(candidate -> candidate.getOriginalIncidentId().equals(original)
                                && candidate.getDuplicateIncidentId().equals(duplicate))
                        .findFirst(),
                Optional::isPresent).orElseThrow();
    }

    private void awaitFact(long incidentId) {
        await().atMost(10, TimeUnit.SECONDS).until(() -> reportCount(incidentId).isPresent());
    }

    private Optional<Integer> reportCount(long incidentId) {
        List<Integer> counts = jdbc.queryForList(
                "select report_count from incident_facts where incident_id = ?", Integer.class, incidentId);
        return counts.stream().findFirst();
    }

    private Long mergedInto(long incidentId) {
        return jdbc.queryForObject("select merged_into_id from incidents where id = ?", Long.class, incidentId);
    }
}
