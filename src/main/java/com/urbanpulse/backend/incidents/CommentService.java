package com.urbanpulse.backend.incidents;

import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.ForbiddenException;
import com.urbanpulse.backend.incidents.domain.Comment;
import com.urbanpulse.backend.incidents.domain.CommentRepository;
import com.urbanpulse.backend.shared.CursorPage;
import com.urbanpulse.backend.shared.PageCursor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

/**
 * Fachada de los comentarios de una incidencia (spec incidents/006, RF13): anadir y listar. Los usan el dueno y el
 * personal municipal; quien puede cada cosa lo decide IncidentService (spec 008).
 */
@Service
public class CommentService {

    private final IncidentService incidentService;
    private final CommentRepository commentRepository;
    private final CurrentUserService currentUserService;
    private final ApplicationEventPublisher eventPublisher;

    public CommentService(IncidentService incidentService, CommentRepository commentRepository,
                          CurrentUserService currentUserService, ApplicationEventPublisher eventPublisher) {
        this.incidentService = incidentService;
        this.commentRepository = commentRepository;
        this.currentUserService = currentUserService;
        this.eventPublisher = eventPublisher;
    }

    /**
     * Anade un comentario del usuario actual (el dueno, o un OPERATOR o TECHNICIAN; spec 008) a la incidencia y
     * publica CommentAdded con su authorId en la misma transaccion. No cambia el estado de la incidencia.
     *
     * @throws IncidentNotFoundException si la incidencia no existe o, para un ciudadano, es de otra persona
     * @throws ForbiddenException si es personal que solo puede verla (ADMIN)
     * @throws IncidentNotAcceptingCommentsException si la incidencia esta en un estado final
     */
    @Transactional
    public CommentResponse add(Long incidentId, AddCommentCommand command) {

        IncidentResponse incident = incidentService.findForContribution(incidentId);
        if (incident.status().isFinal()) {
            throw new IncidentNotAcceptingCommentsException(incidentId, incident.status());
        }

        Long authorId = currentUserService.currentUserId();
        Comment saved = commentRepository.save(Comment.post(
                incidentId, authorId, command.body(), Instant.now(), IncidentService.reportOf(incident, authorId)));
        eventPublisher.publishEvent(
                new CommentAdded(incidentId, saved.getId(), saved.getAuthorId(), saved.getCreatedAt()));
        return toResponse(saved);
    }

    /**
     * Comentarios de una incidencia que el usuario actual puede ver (spec 008), de todos los autores, del mas
     * reciente al mas antiguo, paginados por cursor (spec 006). Se pueden listar en cualquier estado. El controlador
     * valida pageSize (1-100).
     */
    @Transactional(readOnly = true)
    public CursorPage<CommentResponse> findForIncident(Long incidentId, int pageSize, String pageToken) {

        PageCursor cursor = pageToken == null ? null : PageCursor.decode(pageToken);
        incidentService.findForCurrentUser(incidentId);
        Limit limit = Limit.of(pageSize + 1);
        List<Comment> fetched = cursor == null
                ? commentRepository.findByIncidentIdOrderByCreatedAtDescIdDesc(incidentId, limit)
                : commentRepository.findByIncidentIdAfter(incidentId, cursor.createdAt(), cursor.id(), limit);
        return CursorPage.of(fetched, pageSize,
                comment -> new PageCursor(comment.getCreatedAt(), comment.getId()), this::toResponse);
    }

    private CommentResponse toResponse(Comment comment) {

        return new CommentResponse(
                comment.getId(),
                comment.getIncidentId(),
                comment.getAuthorId(),
                comment.getBody(),
                comment.getCreatedAt()
        );
    }
}
