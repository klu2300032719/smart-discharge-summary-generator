package com.example.discharge.ledger.extraction;

import com.example.discharge.ledger.domain.FactType;

/**
 * A fact proposed by an extractor, before any verification.
 *
 * @param groupKey   non-null for medication fields: all fields of one medication entry share it
 * @param value      value as written in the source
 * @param evidence   quote the extractor says contains the value
 * @param page       1-based page the extractor says the quote is on
 * @param confidence extractor-reported confidence 0-1 (NOT a clinical verification signal), may be null
 */
public record RawFact(FactType type, String groupKey, String value, String evidence, int page, Double confidence) {}