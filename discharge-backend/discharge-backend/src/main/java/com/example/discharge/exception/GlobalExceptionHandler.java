package com.example.discharge.exception;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Maps pipeline failures to proper HTTP statuses with a plain-text body (legacy body format). */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(ProcessingException.class)
    public ResponseEntity<String> handle(ProcessingException e) {
        log.warn("Request failed ({}): {}", e.getStatus().value(), e.getMessage());
        return ResponseEntity.status(e.getStatus()).body("Error: " + e.getMessage());
    }
}
