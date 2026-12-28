package com.example.discharge.service;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

/** Default: no cloud OCR, so the pipeline uses local Tesseract. */
@Service
@ConditionalOnProperty(name = "app.ocr.cloud", havingValue = "none", matchIfMissing = true)
public class NoCloudTextExtractor implements CloudTextExtractor {
    @Override
    public String extractText(byte[] bytes) {
        return null;
    }
}
