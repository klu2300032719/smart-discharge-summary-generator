package com.example.discharge.ledger.extraction;

import java.util.List;

/** Validated extractor output plus the raw model response(s), kept for reproducibility. */
public record ExtractionOutput(List<RawFact> facts, String rawResponse) {}