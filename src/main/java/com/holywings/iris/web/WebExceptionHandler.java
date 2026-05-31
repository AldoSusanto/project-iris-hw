package com.holywings.iris.web;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;

/**
 * Minimal, deliberately narrow error handling for the web layer.
 *
 * A body that Jackson cannot bind — malformed JSON, or a wrong-typed field such as
 * {@code "occasions":"birthday"} where a list is expected — surfaces as
 * {@link HttpMessageNotReadableException}. Spring already maps that to 400, but the default
 * body is verbose; we return a clean, stable {@code {"error":"malformed request body"}} instead
 * so a wrong-type field is a tidy 400 rather than leaking internals or reading as a 500.
 *
 * This is NOT a general error framework — it maps exactly one exception. Null/empty fields are
 * valid input (a vague guest) and never reach here.
 */
@RestControllerAdvice
public class WebExceptionHandler {

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Map<String, String>> handleUnreadableBody(HttpMessageNotReadableException ex) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(Map.of("error", "malformed request body"));
    }
}
