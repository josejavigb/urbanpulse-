package com.urbanpulse.backend.lifecycle.domain;

import com.urbanpulse.backend.incidents.IncidentStatus;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface StatusChangeRepository extends JpaRepository<StatusChange, Long> {

    // Primera pagina y siguientes del historial de una incidencia (spec 001, criterio 6): dos metodos en vez de uno
    // con parametros nulos porque PostgreSQL no infiere el tipo de un parametro nulo, como en CommentRepository.
    List<StatusChange> findByIncidentIdOrderByCreatedAtDescIdDesc(Long incidentId, Limit limit);

    @Query("""
            select s from StatusChange s
            where s.incidentId = :incidentId
              and (s.createdAt < :createdAt or (s.createdAt = :createdAt and s.id < :id))
            order by s.createdAt desc, s.id desc""")
    List<StatusChange> findByIncidentIdAfter(@Param("incidentId") Long incidentId,
                                             @Param("createdAt") Instant createdAt,
                                             @Param("id") Long id, Limit limit);

    // Ultimo cambio de una incidencia estrictamente anterior a un instante: si es una solicitud de informacion, el
    // comentario que llega despues responde a ella (spec 003, decision 3).
    Optional<StatusChange> findFirstByIncidentIdAndCreatedAtBeforeOrderByCreatedAtDescIdDesc(Long incidentId,
                                                                                            Instant createdAt);

    // El cambio s es el ultimo de su incidencia, lleva a status y es estrictamente anterior a before: el criterio del
    // cierre automatico (spec 006, decision 4). Lo comparten la seleccion de candidatas y la comprobacion de una sola
    // incidencia dentro de la transaccion del cierre. El not exists usa status_changes_incident_created_idx.
    String LAST_CHANGE_IS_BEFORE = """
            s.toStatus = :status and s.createdAt < :before
              and not exists (select 1 from StatusChange later
                              where later.incidentId = s.incidentId
                                and (later.createdAt > s.createdAt
                                     or (later.createdAt = s.createdAt and later.id > s.id)))""";

    // Las candidatas al cierre automatico: solo los ids, de la resuelta hace mas tiempo a la mas reciente
    @Query("select s.incidentId from StatusChange s where " + LAST_CHANGE_IS_BEFORE + " order by s.createdAt, s.id")
    List<Long> findIncidentIdsWhoseLastChangeIs(@Param("status") IncidentStatus status,
                                                @Param("before") Instant before);

    // La misma condicion para una sola incidencia
    @Query("select count(s) > 0 from StatusChange s where s.incidentId = :incidentId and " + LAST_CHANGE_IS_BEFORE)
    boolean isLastChangeOf(@Param("incidentId") Long incidentId, @Param("status") IncidentStatus status,
                           @Param("before") Instant before);
}
