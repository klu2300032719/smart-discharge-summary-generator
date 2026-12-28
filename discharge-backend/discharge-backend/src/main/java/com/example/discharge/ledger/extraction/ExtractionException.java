package com.example.discharge.ledger.extraction;

/** The extractor could not produce a valid, schema-conforming answer. No facts are saved in that case. */
public class ExtractionException extends RuntimeException {

    private final String rawResponse;

    public ExtractionException(String message, String rawResponse) {
        super(message);
        this.rawResponse = rawResponse;
    }

    public ExtractionException(String message, String rawResponse, Throwable cause) {
        super(message, cause);
        this.rawResponse = rawResponse;
    }

    public String getRawResponse() {
        return rawResponse;
    }
}