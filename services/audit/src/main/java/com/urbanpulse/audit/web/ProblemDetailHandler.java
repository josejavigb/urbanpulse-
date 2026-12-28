package com.urbanpulse.audit.web;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.FieldError;
import org.springframework.validation.ObjectError;
import org.springframework.validation.method.ParameterErrors;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Traduce los errores de la API a ProblemDetail con code y requestId (ADR-0008): 400 MALFORMED_REQUEST,
 * 422 VALIDATION_ERROR con errors[], 500 INTERNAL_ERROR sin detalles y, en una ApiException, su estado y su code.
 */
@RestControllerAdvice
class ProblemDetailHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ProblemDetailHandler.class);

    // En Spring 7 el 422 se llama UNPROCESSABLE_CONTENT; el resto usa el nombre del estado HTTP
    private static final Map<Integer, String> SPRING_CODES = Map.of(
            400, "MALFORMED_REQUEST",
            422, "VALIDATION_ERROR",
            500, "INTERNAL_ERROR");

    // Cualquier excepción no prevista: 500 sin mensaje ni clase en el cuerpo (la traza va al log)
    @ExceptionHandler(Exception.class)
    ResponseEntity<Object> handleUnexpectedException(Exception ex, WebRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.INTERNAL_SERVER_ERROR, "Error interno del servidor");
        return handleExceptionInternal(ex, problem, new HttpHeaders(), HttpStatus.INTERNAL_SERVER_ERROR, request);
    }

    @ExceptionHandler(ApiException.class)
    ResponseEntity<Object> handleApiException(ApiException ex, WebRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(ex.status(), ex.getMessage());
        problem.setProperty("code", ex.code());
        return handleExceptionInternal(ex, problem, new HttpHeaders(), ex.status(), request);
    }

    // Cuerpo o parámetros que incumplen Bean Validation: 422 en vez del 400 de Spring
    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        // Un parámetro que no se puede convertir es un 400: el mensaje de Spring enseñaría las clases de Java
        FieldError unreadable = ex.getBindingResult().getFieldErrors().stream()
                .filter(FieldError::isBindingFailure)
                .findFirst()
                .orElse(null);
        if (unreadable != null) {
            ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                    HttpStatus.BAD_REQUEST, "El valor de '" + unreadable.getField() + "' no se puede leer");
            return handleExceptionInternal(ex, problem, headers, HttpStatus.BAD_REQUEST, request);
        }
        List<FieldViolation> errors = ex.getBindingResult().getAllErrors().stream()
                .map(FieldViolation::of)
                .toList();
        return validationError(ex, errors, headers, request);
    }

    // Parámetros de la URL (o cuerpo, si el método también valida parámetros) que incumplen su restricción
    @Override
    protected ResponseEntity<Object> handleHandlerMethodValidationException(
            HandlerMethodValidationException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        if (ex.isForReturnValue()) {
            // Lo que devuelve el servidor no cumple su restricción: es un fallo nuestro, no del cliente (500)
            return super.handleHandlerMethodValidationException(ex, headers, status, request);
        }
        List<FieldViolation> errors = new ArrayList<>();
        ex.getParameterValidationResults().forEach(result -> {
            if (result instanceof ParameterErrors parameterErrors) {
                parameterErrors.getAllErrors().forEach(error -> errors.add(FieldViolation.of(error)));
            } else {
                String parameter = requestName(result.getMethodParameter());
                result.getResolvableErrors().forEach(
                        error -> errors.add(new FieldViolation(parameter, error.getDefaultMessage())));
            }
        });
        return validationError(ex, errors, headers, request);
    }

    // El nombre que envía el cliente (@RequestParam("page_size")), no el de la variable Java
    private static String requestName(MethodParameter parameter) {
        RequestParam requestParam = parameter.getParameterAnnotation(RequestParam.class);
        if (requestParam != null && !requestParam.name().isEmpty()) {
            return requestParam.name();
        }
        PathVariable pathVariable = parameter.getParameterAnnotation(PathVariable.class);
        if (pathVariable != null && !pathVariable.name().isEmpty()) {
            return pathVariable.name();
        }
        return parameter.getParameterName();
    }

    private ResponseEntity<Object> validationError(
            Exception ex, List<FieldViolation> errors, HttpHeaders headers, WebRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.UNPROCESSABLE_CONTENT, "La petición tiene datos no válidos");
        problem.setProperty("code", "VALIDATION_ERROR");
        problem.setProperty("errors", errors);
        return handleExceptionInternal(ex, problem, headers, HttpStatus.UNPROCESSABLE_CONTENT, request);
    }

    // Todos los errores pasan por aquí, los de Spring MVC y los propios
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(
            Exception ex, Object body, HttpHeaders headers, HttpStatusCode statusCode, WebRequest request) {
        if (statusCode.value() == HttpStatus.INTERNAL_SERVER_ERROR.value()) {
            log.error("Error no previsto en {}", request.getDescription(false), ex);
        }
        ResponseEntity<Object> response = super.handleExceptionInternal(ex, body, headers, statusCode, request);
        if (response != null && response.getBody() instanceof ProblemDetail problem) {
            complete(problem);
        }
        return response;
    }

    private static void complete(ProblemDetail problem) {
        if (problem.getProperties() == null || !problem.getProperties().containsKey("code")) {
            problem.setProperty("code", springCode(problem.getStatus()));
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
     * Una restricción de todo el objeto (a nivel de clase) no tiene campo: field es null.
     */
    record FieldViolation(String field, String message) {

        static FieldViolation of(ObjectError error) {
            String field = error instanceof FieldError fieldError ? fieldError.getField() : null;
            return new FieldViolation(field, error.getDefaultMessage());
        }
    }
}
