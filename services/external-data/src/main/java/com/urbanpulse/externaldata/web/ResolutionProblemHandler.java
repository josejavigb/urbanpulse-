package com.urbanpulse.externaldata.web;

import com.urbanpulse.externaldata.resolution.ResolutionException;
import org.slf4j.MDC;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.*;

@RestControllerAdvice
class ResolutionProblemHandler {
    @ExceptionHandler(ResolutionException.class)
    ResponseEntity<ProblemDetail> resolution(ResolutionException e) { return problem(e.status(),e.getMessage()); }
    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ProblemDetail> malformed() { return problem(400,"MALFORMED_REQUEST"); }
    @ExceptionHandler(org.springframework.web.method.annotation.MethodArgumentTypeMismatchException.class)
    ResponseEntity<ProblemDetail> parameter() { return problem(400,"MALFORMED_REQUEST"); }
    @ExceptionHandler(Exception.class)
    ResponseEntity<ProblemDetail> unexpected(Exception e) {
        if(e instanceof org.springframework.web.ErrorResponse error) {
            int status=error.getStatusCode().value();
            String code=switch(status) {
                case 400 -> "MALFORMED_REQUEST";
                case 404 -> "NOT_FOUND";
                case 405 -> "METHOD_NOT_ALLOWED";
                case 415 -> "UNSUPPORTED_MEDIA_TYPE";
                default -> "INTERNAL_ERROR";
            };
            return problem(status,code);
        }
        org.slf4j.LoggerFactory.getLogger(getClass()).warn("Context resolution failed: {}",e.getClass().getName());
        return problem(500,"INTERNAL_ERROR");
    }
    static ResponseEntity<ProblemDetail> problem(int status,String code) {
        var p=ProblemDetail.forStatus(status); p.setProperty("code",code);p.setProperty("requestId",MDC.get("requestId"));
        if(status==422)p.setProperty("errors",java.util.List.of(java.util.Map.of("field","event","message","Evento no válido")));
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(p);
    }
}
