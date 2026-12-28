package com.example.discharge.ledger.ocr;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import org.junit.jupiter.api.Test;

/** Runs only where Tesseract language data is installed (skipped otherwise). */
class TesseractPageOcrTest {

    private final TesseractPageOcr ocr = new TesseractPageOcr("C:/Program Files/Tesseract-OCR/tessdata");

    @Test
    void readsSyntheticEnglishTextWithLineConfidences() {
        assumeTrue(ocr.supports("eng"), "Tesseract eng data not installed");

        OcrPage page = ocr.read(SyntheticImages.render(
                "SYNTHETIC SAMPLE - NOT A REAL PRESCRIPTION",
                "Tab Paracetamol 500 mg twice daily for 5 days"), "eng");

        String text = page.text().toLowerCase();
        assertTrue(text.contains("paracetamol"), page.text());
        assertTrue(text.contains("500"), page.text());
        assertFalse(page.lines().isEmpty());
        assertNotNull(page.meanConfidence());
        assertTrue(page.meanConfidence() > 50, "confidence " + page.meanConfidence());
        // spans must map back into the page text exactly
        for (OcrPage.LineSpan s : page.lines()) {
            assertTrue(s.start() >= 0 && s.end() <= page.text().length() && s.start() < s.end());
        }
    }

    @Test
    void supportsReportsMissingLanguageData() {
        assertFalse(ocr.supports("zzz"));
        assertFalse(ocr.supports(""));
        assertFalse(new TesseractPageOcr("C:/does/not/exist").supports("eng"));
    }
}