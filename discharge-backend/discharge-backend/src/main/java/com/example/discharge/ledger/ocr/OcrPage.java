package com.example.discharge.ledger.ocr;

import java.util.List;

/**
 * Result of reading one page.
 *
 * @param text           verbatim page text (lines joined with \n)
 * @param meanConfidence mean OCR confidence on a 0-100 scale, or null when no OCR was involved
 * @param lines          line spans over {@code text} with per-line confidence (may be empty)
 * @param engine         label of the engine that produced the text (stored for provenance)
 */
public record OcrPage(String text, Double meanConfidence, List<LineSpan> lines, String engine) {

    /** @param start inclusive UTF-16 offset into the page text; @param end exclusive */
    public record LineSpan(int start, int end, double confidence) {}
}