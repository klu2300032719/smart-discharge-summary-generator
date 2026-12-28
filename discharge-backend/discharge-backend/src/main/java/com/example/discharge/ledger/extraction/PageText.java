package com.example.discharge.ledger.extraction;

/** One page of verbatim source text handed to an extractor. */
public record PageText(int pageNo, String text) {}