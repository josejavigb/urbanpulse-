package com.urbanpulse.backend.incidents;

import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.ForbiddenException;
import com.urbanpulse.backend.incidents.domain.Comment;
import com.urbanpulse.backend.incidents.domain.CommentRepository;
import com.urbanpulse.backend.shared.CursorPage;
import com.urbanpulse.backend.shared.PageCursor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Limit;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CommentServiceTest {

    @Mock
    private IncidentService incidentService;

    @Mock
    private CommentRepository commentRepository;

    @Mock
    private CurrentUserService currentUserService;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    private CommentService service;

    @BeforeEach
    void setUp() {
        service = new CommentService(incidentService, commentRepository, currentUserService, eventPublisher);
    }

    @Test
    void add_onOwnIncident_publishesCommentAddedWithTheSavedComment() {
        // given (spec lifecycle/003): el id sale del comentario guardado
        when(incidentService.findForContribution(42L)).thenReturn(incidentResponse(7L, IncidentStatus.REPORTED));
        when(currentUserService.currentUserId()).thenReturn(7L);
        when(commentRepository.save(any(Comment.class))).thenAnswer(invocation -> {
            Comment comment = invocation.getArgument(0);
            ReflectionTestUtils.setField(comment, "id", 9L);
            return comment;
        });

        // when
        CommentResponse response = service.add(42L, new AddCommentCommand("Adjunto la foto"));

        // then
        ArgumentCaptor<CommentAdded> captor = ArgumentCaptor.forClass(CommentAdded.class);
        verify(eventPublisher).publishEvent(captor.capture());
        CommentAdded event = captor.getValue();
        assertThat(event.incidentId()).isEqualTo(42L);
        assertThat(event.commentId()).isEqualTo(9L);
        assertThat(event.authorId()).isEqualTo(7L);
        assertThat(event.createdAt()).isEqualTo(response.createdAt());
    }

    @Test
    void add_onOthersIncident_publishesCommentAddedWithCurrentUserAsAuthor() {
        // given: el personal comenta una incidencia ajena (reporter 8, usuario actual 7)
        when(incidentService.findForContribution(42L)).thenReturn(incidentResponse(8L, IncidentStatus.REPORTED));
        when(currentUserService.currentUserId()).thenReturn(7L);
        when(commentRepository.save(any(Comment.class))).thenAnswer(invocation -> {
            Comment comment = invocation.getArgument(0);
            ReflectionTestUtils.setField(comment, "id", 9L);
            return comment;
        });

        // when
        service.add(42L, new AddCommentCommand("Cuadrilla en camino"));

        // then: el personal comenta: CommentAdded lleva su authorId (spec 008, decision 7)
        ArgumentCaptor<CommentAdded> captor = ArgumentCaptor.forClass(CommentAdded.class);
        verify(eventPublisher).publishEvent(captor.capture());
        assertThat(captor.getValue().authorId()).isEqualTo(7L);
        assertThat(captor.getValue().commentId()).isEqualTo(9L);
    }

    @ParameterizedTest
    @EnumSource(value = IncidentStatus.class, names = {"REJECTED", "CLOSED"})
    void add_inFinalStatus_publishesNothing(IncidentStatus status) {
        // given
        when(incidentService.findForContribution(42L)).thenReturn(incidentResponse(7L, status));

        // when
        catchThrowableOfType(() -> service.add(42L, new AddCommentCommand("texto")),
                IncidentNotAcceptingCommentsException.class);

        // then
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void add_onOwnIncident_savesBodyWithCurrentUserAsAuthor() {
        // given: reporterId distinto del usuario actual, para que el autor solo pueda salir de currentUserId
        when(incidentService.findForContribution(42L)).thenReturn(incidentResponse(8L, IncidentStatus.REPORTED));
        when(currentUserService.currentUserId()).thenReturn(7L);
        when(commentRepository.save(any(Comment.class))).thenAnswer(invocation -> invocation.getArgument(0));

        // when
        CommentResponse response = service.add(42L, new AddCommentCommand("La farola sigue apagada"));

        // then
        ArgumentCaptor<Comment> captor = ArgumentCaptor.forClass(Comment.class);
        verify(commentRepository).save(captor.capture());
        Comment saved = captor.getValue();
        assertThat(saved.getBody()).isEqualTo("La farola sigue apagada");
        assertThat(saved.getAuthorId()).isEqualTo(7L);
        assertThat(saved.getIncidentId()).isEqualTo(42L);

        assertThat(response.incidentId()).isEqualTo(42L);
        assertThat(response.authorId()).isEqualTo(7L);
        assertThat(response.body()).isEqualTo("La farola sigue apagada");
        assertThat(response.createdAt()).isNotNull();
    }

    @ParameterizedTest
    @EnumSource(value = IncidentStatus.class, mode = EnumSource.Mode.EXCLUDE, names = {"REJECTED", "CLOSED"})
    void add_inNonFinalStatus_saves(IncidentStatus status) {
        // given
        when(incidentService.findForContribution(42L)).thenReturn(incidentResponse(7L, status));
        when(currentUserService.currentUserId()).thenReturn(7L);
        when(commentRepository.save(any(Comment.class))).thenAnswer(invocation -> invocation.getArgument(0));

        // when
        service.add(42L, new AddCommentCommand("texto"));

        // then
        verify(commentRepository).save(any(Comment.class));
    }

    @ParameterizedTest
    @EnumSource(value = IncidentStatus.class, names = {"REJECTED", "CLOSED"})
    void add_inFinalStatus_throws409AndSavesNothing(IncidentStatus status) {
        // given
        when(incidentService.findForContribution(42L)).thenReturn(incidentResponse(7L, status));

        // when
        IncidentNotAcceptingCommentsException exception = catchThrowableOfType(
                () -> service.add(42L, new AddCommentCommand("texto")),
                IncidentNotAcceptingCommentsException.class);

        // then
        assertThat(exception).isNotNull();
        assertThat(exception.code()).isEqualTo("INCIDENT_NOT_ACCEPTING_COMMENTS");
        assertThat(exception.getMessage())
                .isEqualTo("La incidencia 42 está en estado " + status + " y no admite comentarios");
        verifyNoInteractions(commentRepository);
    }

    @Test
    void add_onOthersOrMissingIncident_propagatesIncidentNotFound() {
        // given
        when(incidentService.findForContribution(42L)).thenThrow(new IncidentNotFoundException(42L));

        // when
        IncidentNotFoundException exception = catchThrowableOfType(
                () -> service.add(42L, new AddCommentCommand("texto")), IncidentNotFoundException.class);

        // then
        assertThat(exception).isNotNull();
        assertThat(exception.code()).isEqualTo("INCIDENT_NOT_FOUND");
        verifyNoInteractions(commentRepository);
    }

    @Test
    void add_whenContributionForbidden_propagates403AndPublishesNothing() {
        // given
        when(incidentService.findForContribution(42L)).thenThrow(new ForbiddenException());

        // when
        ForbiddenException exception = catchThrowableOfType(
                () -> service.add(42L, new AddCommentCommand("texto")), ForbiddenException.class);

        // then
        assertThat(exception).isNotNull();
        verifyNoInteractions(commentRepository, eventPublisher);
    }

    @Test
    void findForIncident_withoutToken_queriesFirstPageWithPageSizePlusOne() {
        // given
        when(incidentService.findForCurrentUser(42L)).thenReturn(incidentResponse(7L, IncidentStatus.REPORTED));
        when(commentRepository.findByIncidentIdOrderByCreatedAtDescIdDesc(42L, Limit.of(3)))
                .thenReturn(List.of(commentOf(2L), commentOf(1L)));

        // when
        CursorPage<CommentResponse> page = service.findForIncident(42L, 2, null);

        // then
        assertThat(page.items()).hasSize(2);
        assertThat(page.items().get(0).incidentId()).isEqualTo(42L);
        assertThat(page.items().get(0).body()).isEqualTo("texto");
        assertThat(page.nextPageToken()).isNull();
        verify(commentRepository).findByIncidentIdOrderByCreatedAtDescIdDesc(42L, Limit.of(3));
    }

    @Test
    void findForIncident_withToken_queriesAfterCursor() {
        // given
        Instant cursorTime = Instant.parse("2026-10-25T19:05:00Z");
        String token = new PageCursor(cursorTime, 10L).encode();
        when(incidentService.findForCurrentUser(42L)).thenReturn(incidentResponse(7L, IncidentStatus.REPORTED));
        when(commentRepository.findByIncidentIdAfter(42L, cursorTime, 10L, Limit.of(3)))
                .thenReturn(List.of(commentOf(9L), commentOf(8L), commentOf(7L)));

        // when
        CursorPage<CommentResponse> page = service.findForIncident(42L, 2, token);

        // then
        assertThat(page.items()).hasSize(2);
        assertThat(page.nextPageToken()).isNotNull();
        verify(commentRepository).findByIncidentIdAfter(42L, cursorTime, 10L, Limit.of(3));
    }

    @Test
    void findForIncident_withUndecodableToken_throws400BeforeCheckingIncident() {
        // when
        PageCursor.InvalidPageTokenException exception = catchThrowableOfType(
                () -> service.findForIncident(42L, 20, "%%%"), PageCursor.InvalidPageTokenException.class);

        // then
        assertThat(exception).isNotNull();
        verifyNoInteractions(incidentService, commentRepository);
    }

    @ParameterizedTest
    @EnumSource(value = IncidentStatus.class, names = {"REJECTED", "CLOSED"})
    void findForIncident_inFinalStatus_returnsPage(IncidentStatus status) {
        // given
        when(incidentService.findForCurrentUser(42L)).thenReturn(incidentResponse(7L, status));
        when(commentRepository.findByIncidentIdOrderByCreatedAtDescIdDesc(42L, Limit.of(21)))
                .thenReturn(List.of(commentOf(1L)));

        // when
        CursorPage<CommentResponse> page = service.findForIncident(42L, 20, null);

        // then
        assertThat(page.items()).hasSize(1);
        assertThat(page.nextPageToken()).isNull();
    }

    private static Comment commentOf(Long id) {
        Comment comment = Comment.post(42L, 7L, "texto", Instant.parse("2026-10-25T19:00:00Z"), null);
        ReflectionTestUtils.setField(comment, "id", id);
        return comment;
    }

    private static IncidentResponse incidentResponse(Long reporterId, IncidentStatus status) {
        Instant now = Instant.parse("2026-10-24T09:30:00Z");
        return new IncidentResponse(42L, UUID.fromString("5d0f3c1e-8a4b-4f6e-9c2d-1a7b3e5f9d42"), reporterId, "Farola apagada", "Calle Larios", 3L, 36.7196, -4.4214,
                LocationSource.MAP, null, null, status, null, now, now);
    }
}
