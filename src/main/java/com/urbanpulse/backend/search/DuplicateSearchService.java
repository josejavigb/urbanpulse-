package com.urbanpulse.backend.search;

import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.incidents.IncidentService;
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

/**
 * Gestión manual de candidatos a duplicado: listar, confirmar y rechazar (spec search/005).
 * Solo accesible a OPERATOR, TECHNICIAN y ADMIN.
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
        currentUserService.requireAnyRole(Role.OPERATOR, Role.TECHNICIAN, Role.ADMIN);
        int size = pageSize < 1 ? DEFAULT_PAGE_SIZE : pageSize;

        List<DuplicateCandidate> rows;
        if (pageToken == null || pageToken.isBlank()) {
            rows = repository.findByStatusOrderByScoreDescIdDesc(CandidateStatus.PENDING, Limit.of(size + 1));
        } else {
            double[] cursor = decodeCursor(pageToken);
            rows = repository.findByStatusAfterCursor(CandidateStatus.PENDING, cursor[0], (long) cursor[1],
                    Limit.of(size + 1));
        }

        return page(rows, size);
    }

    /**
     * Lista los candidatos pendientes generados para la incidencia consultada (spec search/006).
     */
    @Transactional(readOnly = true)
    public CursorPage<DuplicateCandidateResponse> listForIncident(Long incidentId, String pageToken, int pageSize) {
        currentUserService.requireAnyRole(Role.OPERATOR, Role.TECHNICIAN, Role.ADMIN);
        incidentService.findById(incidentId);
        int size = pageSize < 1 ? DEFAULT_PAGE_SIZE : pageSize;

        List<DuplicateCandidate> rows;
        if (pageToken == null || pageToken.isBlank()) {
            rows = repository.findByDuplicateIncidentIdAndStatusOrderByScoreDescIdDesc(
                    incidentId, CandidateStatus.PENDING, Limit.of(size + 1));
        } else {
            double[] cursor = decodeCursor(pageToken);
            rows = repository.findByDuplicateIncidentIdAndStatusAfterCursor(
                    incidentId, CandidateStatus.PENDING, cursor[0], (long) cursor[1], Limit.of(size + 1));
        }

        return page(rows, size);
    }

    private CursorPage<DuplicateCandidateResponse> page(List<DuplicateCandidate> rows, int size) {
        boolean hasNext = rows.size() > size;
        List<DuplicateCandidate> page = hasNext ? rows.subList(0, size) : rows;
        String nextToken = hasNext ? encodeCursor(page.get(size - 1).getScore(), page.get(size - 1).getId()) : null;
        return new CursorPage<>(page.stream().map(this::toResponse).toList(), nextToken);
    }

    /**
     * Confirma el candidato: la incidencia duplicada se considera efectivamente duplicada (spec 005).
     */
    @Transactional
    public DuplicateCandidateResponse confirmDuplicate(Long id) {
        currentUserService.requireAnyRole(Role.OPERATOR, Role.TECHNICIAN, Role.ADMIN);
        DuplicateCandidate candidate = findOrThrow(id);
        if (candidate.getStatus() != CandidateStatus.PENDING) {
            throw new CandidateAlreadyReviewedException(id);
        }
        candidate.confirm(currentUserService.currentUserId());
        return toResponse(candidate);
    }

    /**
     * Rechaza el candidato: las dos incidencias no son duplicados (spec 005).
     */
    @Transactional
    public DuplicateCandidateResponse rejectDuplicate(Long id) {
        currentUserService.requireAnyRole(Role.OPERATOR, Role.TECHNICIAN, Role.ADMIN);
        DuplicateCandidate candidate = findOrThrow(id);
        if (candidate.getStatus() != CandidateStatus.PENDING) {
            throw new CandidateAlreadyReviewedException(id);
        }
        candidate.reject(currentUserService.currentUserId());
        return toResponse(candidate);
    }

    // --- Helpers ---

    private DuplicateCandidate findOrThrow(Long id) {
        return repository.findById(id)
                .orElseThrow(() -> new DuplicateCandidateNotFoundException(id));
    }

    private DuplicateCandidateResponse toResponse(DuplicateCandidate c) {
        return new DuplicateCandidateResponse(
                c.getId(),
                c.getOriginalIncidentId(),
                c.getDuplicateIncidentId(),
                c.getScore(),
                c.getStatus(),
                c.getCreatedAt(),
                c.getReviewedAt(),
                c.getReviewedBy()
        );
    }

    // Cursor interno para paginación por (score desc, id desc).
    // Formato: Base64Url("score|id")
    static String encodeCursor(double score, Long id) {
        String payload = score + "|" + id;
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(payload.getBytes(StandardCharsets.UTF_8));
    }

    private double[] decodeCursor(String token) {
        try {
            String payload = new String(Base64.getUrlDecoder().decode(token), StandardCharsets.UTF_8);
            int sep = payload.lastIndexOf('|');
            double score = Double.parseDouble(payload.substring(0, sep));
            long id = Long.parseLong(payload.substring(sep + 1));
            return new double[]{score, id};
        } catch (Exception e) {
            throw new PageCursor.InvalidPageTokenException(token);
        }
    }
}
