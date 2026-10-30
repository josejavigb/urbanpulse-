package com.urbanpulse.backend.incidents.web;

import com.urbanpulse.backend.incidents.AddCommentCommand;
import com.urbanpulse.backend.incidents.CommentResponse;
import com.urbanpulse.backend.incidents.CommentService;
import com.urbanpulse.backend.shared.CursorPage;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.net.URI;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

@RestController
@RequestMapping("/api/v1")
public class CommentController {

    private final CommentService commentService;

    public CommentController(CommentService commentService) {
        this.commentService = commentService;
    }

    /**
     * Anade un comentario a una incidencia (spec incidents/006). El body se guarda tal cual: el cliente lo
     * muestra como texto.
     */
    @ApiResponse(responseCode = "201", description = "Created")
    @PostMapping("/incidents/{id}/comments")
    public ResponseEntity<CommentResponse> add(
            @PathVariable Long id, @Valid @RequestBody CommentCreateRequest request) {
        CommentResponse response = commentService.add(id, new AddCommentCommand(request.body()));
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{commentId}")
                .buildAndExpand(response.id())
                .toUri();

        return ResponseEntity.created(location).body(response);
    }

    /** Lista los comentarios de una incidencia con paginacion por cursor (spec incidents/006). */
    @GetMapping("/incidents/{id}/comments")
    public CursorPage<CommentResponse> list(
            @PathVariable Long id,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int pageSize,
            @RequestParam(required = false) String pageToken) {
        return commentService.findForIncident(id, pageSize, pageToken);
    }
}
