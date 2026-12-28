package com.example.discharge.ledger.extraction;

import java.util.List;

/**
 * Pluggable source of proposed facts. The first implementation calls Groq (external, synthetic data only);
 * a local model can be added later without touching the ledger.
 *
 * Implementations MUST return only schema-valid facts (see ExtractionResponseParser) or throw
 * ExtractionException. Their output is never trusted as clinically verified.
 */
public interface FactExtractor {

    /** Stable identifier stored on every extraction run, e.g. "groq-llm". */
    String id();

    /** Model name/version, stored on every extraction run. */
    String model();

    String promptVersion();

    String schemaVersion();

    /** true if page text leaves this machine (then ALLOW_EXTERNAL_LLM and a synthetic declaration are required). */
    boolean isExternal();

    ExtractionOutput extract(List<PageText> pages);
}