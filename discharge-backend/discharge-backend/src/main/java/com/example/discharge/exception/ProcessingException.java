package com.example.discharge.exception;

import org.springframework.http.HttpStatus;

/**
 * A pipeline failure that must be reported as an HTTP error instead of being
 * returned as ordinary text (which the UI would show as clinical content).
 */
public class ProcessingException extends RuntimeException {

    private final HttpStatus status;

    public ProcessingException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public ProcessingException(HttpStatus status, String message, Throwable cause) {
        super(message, cause);
        this.status = status;
    }

    public HttpStatus getStatus() {
        return status;
    }
}
