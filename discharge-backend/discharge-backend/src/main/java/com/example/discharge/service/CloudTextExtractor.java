package com.example.discharge.service;

/** Optional cloud OCR engine. Returns null/blank when it cannot extract text. */
public interface CloudTextExtractor {
    String extractText(byte[] bytes);
}
