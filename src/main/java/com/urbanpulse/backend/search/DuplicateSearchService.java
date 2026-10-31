package com.urbanpulse.backend.search;

import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.search.model.CandidateNotFoundException;
import com.urbanpulse.backend.search.model.CandidateStatus;
import com.urbanpulse.backend.search.model.DuplicateCandidate;
import com.urbanpulse.backend.search.repository.DuplicateCandidateRepository;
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
     * Lista candidatos PENDING ordenados por score descendente, paginados por cursor (spec 005).
     */
    @Transactional(readOnly = true)
    public CursorPage<DuplicateCandidateResponse> listPending(String pageToken, int pageSize) {
        currentUserService.requireAnyRole(Role.OPERATOR);
        int size = pageSize < 1 ? DEFAULT_PAGE_SIZE : pageSize;

        List<DuplicateCandidate> rows;
        if (pageToken == null || pageToken.isBlank()) {
            rows = repository.findByStatusOrderBySimilarityScoreDescIdDesc(
                    CandidateStatus.PENDING, Limit.of(size + 1));
        } else {
            SearchCursor cursor = decodeCursor(pageToken);
            rows = repository.findByStatusAfterCursor(CandidateStatus.PENDING, cursor.score(), cursor.id(),
                    Limit.of(size + 1));
        }

        return page(rows, size);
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

    @Transactional(readOnly = true)
    public List<DuplicateCandidateResponse> getCandidatesForIncident(Long originalIncidentId) {
        currentUserService.requireAnyRole(Role.OPERATOR);
        return repository.findByOriginalIncidentId(originalIncidentId).stream()
                .map(this::toResponse)
                .toList();
    }

    private CursorPage<DuplicateCandidateResponse> page(List<DuplicateCandidate> rows, int size) {
        boolean hasNext = rows.size() > size;
        List<DuplicateCandidate> page = hasNext ? rows.subList(0, size) : rows;
        String nextToken = hasNext
                ? encodeCursor(page.get(size - 1).getSimilarityScore(), page.get(size - 1).getId())
                : null;
        return new CursorPage<>(page.stream().map(this::toResponse).toList(), nextToken);
    }

    /**
     * Confirma el candidato: la incidencia duplicada se considera efectivamente duplicada (spec 005).
     */
    @Transactional
    public DuplicateCandidateResponse confirmDuplicate(UUID id) {
        currentUserService.requireAnyRole(Role.OPERATOR);
        DuplicateCandidate candidate = findOrThrow(id);
        candidate.decide(CandidateStatus.CONFIRMED, null);
        return toResponse(repository.save(candidate));
    }

    /**
     * Rechaza el candidato: las dos incidencias no son duplicados (spec 005).
     */
    @Transactional
    public DuplicateCandidateResponse rejectDuplicate(UUID id) {
        currentUserService.requireAnyRole(Role.OPERATOR);
        DuplicateCandidate candidate = findOrThrow(id);
        candidate.decide(CandidateStatus.REJECTED, null);
        return toResponse(repository.save(candidate));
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

    // Cursor interno para paginación por (score desc, id desc).
    // Formato: Base64Url("score|id")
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
