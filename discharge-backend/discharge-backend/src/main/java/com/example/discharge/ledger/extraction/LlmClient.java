package com.example.discharge.ledger.extraction;

/** Minimal chat-completion abstraction so extractors can be tested without a network. */
public interface LlmClient {

    /** @return the model's raw text answer (expected to be a JSON document) */
    String complete(String systemPrompt, String userPrompt);
}