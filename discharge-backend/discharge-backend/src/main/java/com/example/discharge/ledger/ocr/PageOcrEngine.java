package com.example.discharge.ledger.ocr;

import java.awt.image.BufferedImage;

/** Reads the text of a page image. Pluggable so tests (and future engines) need no native OCR. */
public interface PageOcrEngine {

    /** @param languages Tesseract-style language string such as "eng" or "eng+tel" */
    OcrPage read(BufferedImage image, String languages);

    /** @return true if language data for every code in {@code languages} is available */
    boolean supports(String languages);

    /** Label stored with each page for provenance, e.g. "tesseract". */
    String engineName();
}