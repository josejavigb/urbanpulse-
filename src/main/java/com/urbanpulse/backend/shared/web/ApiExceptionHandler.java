package com.urbanpulse.backend.shared.web;

import com.urbanpulse.backend.shared.DomainException;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.FieldError;
import org.springframework.validation.method.ParameterErrors;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Traduce cualquier error de la API a ProblemDetail con code (ADR-0008, spec identity/002).
 */
@RestControllerAdvice
class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    // Códigos de la spec para los errores de Spring MVC. Tabla explícita porque en Spring 7 el 413 y el 422
    // se llaman CONTENT_TOO_LARGE y UNPROCESSABLE_CONTENT; el resto usa el nombre de su estado HTTP.
    private static final Map<Integer, String> SPRING_CODES = Map.of(
            400, "MALFORMED_REQUEST",
            404, "NOT_FOUND",
            405, "METHOD_NOT_ALLOWED",
            413, "PAYLOAD_TOO_LARGE",
            415, "UNSUPPORTED_MEDIA_TYPE",
            422, "VALIDATION_ERROR",
            500, "INTERNAL_ERROR");

    @ExceptionHandler(DomainException.class)
    ResponseEntity<Object> handleDomainException(DomainException ex, WebRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(ex.status(), ex.getMessage());
        problem.setProperty("code", ex.code());
        return handleExceptionInternal(ex, problem, new HttpHeaders(), ex.status(), request);
    }

    // Cualquier excepción no prevista: 500 sin mensaje, clase ni traza en el cuerpo (la traza va al log en
    // handleExceptionInternal). Los errores que Spring ya sabe tratar (por ejemplo, ResponseStatusException)
    // tienen un manejador más específico en ResponseEntityExceptionHandler, así que no llegan aquí.
    @ExceptionHandler(Exception.class)
    ResponseEntity<Object> handleUnexpectedException(Exception ex, WebRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.INTERNAL_SERVER_ERROR, "Error interno del servidor");
        return handleExceptionInternal(ex, problem, new HttpHeaders(), HttpStatus.INTERNAL_SERVER_ERROR, request);
    }

    // Cuerpo que incumple Bean Validation: 422 en vez del 400 de Spring
    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        List<FieldViolation> errors = ex.getBindingResult().getFieldErrors().stream()
                .map(FieldViolation::of)
                .toList();
        return validationError(ex, errors, headers, request);
    }

    // Parámetros de la URL (o cuerpo, si el método también valida parámetros) que incumplen su restricción
    @Override
    protected ResponseEntity<Object> handleHandlerMethodValidationException(
            HandlerMethodValidationException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        List<FieldViolation> errors = new ArrayList<>();
        ex.getParameterValidationResults().forEach(result -> {
            if (result instanceof ParameterErrors parameterErrors) {
                parameterErrors.getFieldErrors().forEach(error -> errors.add(FieldViolation.of(error)));
            } else {
                String parameter = result.getMethodParameter().getParameterName();
                result.getResolvableErrors().forEach(
                        error -> errors.add(new FieldViolation(parameter, error.getDefaultMessage())));
            }
        });
        return validationError(ex, errors, headers, request);
    }

    private ResponseEntity<Object> validationError(
            Exception ex, List<FieldViolation> errors, HttpHeaders headers, WebRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.UNPROCESSABLE_CONTENT, "La petición tiene datos no válidos");
        problem.setProperty("code", "VALIDATION_ERROR");
        problem.setProperty("errors", errors);
        return handleExceptionInternal(ex, problem, headers, HttpStatus.UNPROCESSABLE_CONTENT, request);
    }

    // Todos los errores pasan por aquí, los de Spring MVC y los de dominio
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(
            Exception ex, Object body, HttpHeaders headers, HttpStatusCode statusCode, WebRequest request) {
        // Todo 5xx deja su traza en el log, también los que genera Spring (por ejemplo, un cuerpo que no se puede escribir)
        if (statusCode.is5xxServerError()) {
            log.error("Error no previsto en {}", request.getDescription(false), ex);
        }
        ResponseEntity<Object> response = super.handleExceptionInternal(ex, body, headers, statusCode, request);
        if (response != null && response.getBody() instanceof ProblemDetail problem) {
            complete(problem, request);
        }
        return response;
    }

    private static void complete(ProblemDetail problem, WebRequest request) {
        if (problem.getProperties() == null || !problem.getProperties().containsKey("code")) {
            problem.setProperty("code", springCode(problem.getStatus()));
        }
        if (problem.getInstance() == null && request instanceof ServletWebRequest servletRequest) {
            problem.setInstance(URI.create(servletRequest.getRequest().getRequestURI()));
        }
        String requestId = MDC.get(RequestIdFilter.MDC_KEY);
        if (requestId != null) {
            problem.setProperty("requestId", requestId);
        }
    }

    private static String springCode(int status) {
        HttpStatus httpStatus = HttpStatus.resolve(status);
        return SPRING_CODES.getOrDefault(status, httpStatus != null ? httpStatus.name() : String.valueOf(status));
    }

    /**
     * Un elemento de errors[]: el campo o parámetro incumplido y el mensaje de su restricción.
     */
    record FieldViolation(String field, String message) {

        static FieldViolation of(FieldError error) {
            return new FieldViolation(error.getField(), error.getDefaultMessage());
        }
    }
}
