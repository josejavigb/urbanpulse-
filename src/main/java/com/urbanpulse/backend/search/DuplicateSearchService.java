package com.urbanpulse.backend.search;

import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.incidents.IncidentMergeResult;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.search.domain.CandidateNotFoundException;
import com.urbanpulse.backend.search.domain.CandidateStatus;
import com.urbanpulse.backend.search.domain.DuplicateCandidate;
import com.urbanpulse.backend.search.domain.DuplicateCandidateRepository;
import com.urbanpulse.backend.shared.CursorPage;
import com.urbanpulse.backend.shared.PageCursor;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

/**
 * Gestión manual de candidatos a duplicado: listar, confirmar y rechazar (spec search/005).
 * La consulta generada automáticamente por search/006 tiene una ruta separada.
 */
@Service
public class DuplicateSearchService {

    private static final int DEFAULT_PAGE_SIZE = 20;

    private final DuplicateCandidateRepository repository;
    private final CurrentUserService currentUserService;
    private final IncidentService incidentService;

    public DuplicateSearchService(DuplicateCandidateRepository repository,
                                  CurrentUserService currentUserService,
                                  IncidentService incidentService) {
        this.repository = repository;
        this.currentUserService = currentUserService;
        this.incidentService = incidentService;
    }

    /**
     * Lista los candidatos pendientes generados para la incidencia consultada (spec search/006).
     */
    @Transactional(readOnly = true)
    public CursorPage<DuplicateCandidateResponse> listForIncident(Long incidentId, String pageToken, int pageSize) {
        currentUserService.requireAnyRole(Role.OPERATOR);
        incidentService.findById(incidentId);
        int size = pageSize < 1 ? DEFAULT_PAGE_SIZE : pageSize;

        List<DuplicateCandidate> rows;
        if (pageToken == null || pageToken.isBlank()) {
            rows = repository.findByDuplicateIncidentIdAndStatusOrderBySimilarityScoreDescIdDesc(
                    incidentId, CandidateStatus.PENDING, Limit.of(size + 1));
        } else {
            SearchCursor cursor = decodeCursor(pageToken);
            rows = repository.findByDuplicateIncidentIdAndStatusAfterCursor(
                    incidentId, CandidateStatus.PENDING, cursor.score(), cursor.id(), Limit.of(size + 1));
        }

        return page(rows, size);
    }

    @Transactional
    public DuplicateCandidateResponse confirm(UUID id, String reason) {
        currentUserService.requireAnyRole(Role.OPERATOR);
        DuplicateCandidate candidate = findOrThrow(id);
        candidate.decide(CandidateStatus.CONFIRMED, reason);
        return toResponse(repository.save(candidate));
    }

    @Transactional
    public DuplicateCandidateResponse reject(UUID id, String reason) {
        currentUserService.requireAnyRole(Role.OPERATOR);
        DuplicateCandidate candidate = findOrThrow(id);
        candidate.decide(CandidateStatus.REJECTED, reason);
        return toResponse(repository.save(candidate));
    }

    /**
     * Une las dos incidencias del candidato en la superviviente elegida (spec search/016). Todo va en una transacción:
     * IncidentService.merge se une a ella, así que si falla el candidato no cambia. Con la misma clave, incidents repite
     * su resultado y el candidato ya está MERGED con esa superviviente, así que la respuesta es la misma (criterio 5).
     */
    @Transactional
    public MergeCandidateResponse merge(UUID id, Long survivorIncidentId, String reason, UUID idempotencyKey) {
        currentUserService.requireAnyRole(Role.OPERATOR);
        DuplicateCandidate candidate = findOrThrow(id);
        if (survivorIncidentId == null || !candidate.involves(survivorIncidentId)) {
            throw new InvalidMergeSurvivorException();
        }
        candidate.requireMergeableInto(survivorIncidentId);
        IncidentMergeResult result = incidentService.merge(
                survivorIncidentId, candidate.otherThan(survivorIncidentId), reason, idempotencyKey);
        candidate.merge(survivorIncidentId, reason);
        DuplicateCandidate saved = repository.save(candidate);
        return new MergeCandidateResponse(toResponse(saved), result.survivorId(), result.absorbedId(),
                result.reportCount());
    }

    // --- Helpers ---

    private DuplicateCandidate findOrThrow(UUID id) {
        return repository.findById(id)
                .orElseThrow(() -> new CandidateNotFoundException(id));
    }

    private DuplicateCandidateResponse toResponse(DuplicateCandidate c) {
        return new DuplicateCandidateResponse(
                c.getId(),
                c.getOriginalIncidentId(),
                c.getDuplicateIncidentId(),
                c.getSimilarityScore(),
                c.getStatus(),
                c.getCreatedAt(),
                c.getDecisionReason()
        );
    }

    private CursorPage<DuplicateCandidateResponse> page(List<DuplicateCandidate> fetched, int pageSize) {
        boolean hasNext = fetched.size() > pageSize;
        List<DuplicateCandidate> rows = hasNext ? fetched.subList(0, pageSize) : fetched;
        String nextPageToken = null;
        if (hasNext) {
            DuplicateCandidate last = rows.get(pageSize - 1);
            nextPageToken = encodeCursor(last.getSimilarityScore(), last.getId());
        }
        return new CursorPage<>(rows.stream().map(this::toResponse).toList(), nextPageToken);
    }

    // Cursor interno para paginación por (similarityScore desc, id desc).
    // Formato: Base64Url("similarityScore|id")
    static String encodeCursor(double score, UUID id) {
        String payload = score + "|" + id;
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(payload.getBytes(StandardCharsets.UTF_8));
    }

    private SearchCursor decodeCursor(String token) {
        try {
            String payload = new String(Base64.getUrlDecoder().decode(token), StandardCharsets.UTF_8);
            int sep = payload.lastIndexOf('|');
            if (sep < 0) {
                throw new IllegalArgumentException("Invalid cursor");
            }
            double score = Double.parseDouble(payload.substring(0, sep));
            UUID id = UUID.fromString(payload.substring(sep + 1));
            return new SearchCursor(score, id);
        } catch (IllegalArgumentException e) {
            throw new PageCursor.InvalidPageTokenException(token);
        }
    }

    private record SearchCursor(double score, UUID id) {}
}
