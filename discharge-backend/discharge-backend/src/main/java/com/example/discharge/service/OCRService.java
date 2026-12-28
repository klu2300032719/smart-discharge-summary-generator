package com.example.discharge.service;

import net.sourceforge.tess4j.Tesseract;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

/** Local, free OCR using Tesseract (via Tess4J). */
@Service
public class OCRService {

    private static final Logger log = LoggerFactory.getLogger(OCRService.class);

    private final String tessdataPath;
    private final String languages;

    public OCRService(
            @Value("${app.ocr.tessdata-path:C:/Program Files/Tesseract-OCR/tessdata}") String tessdataPath,
            @Value("${app.ocr.languages:eng}") String languages) {
        this.tessdataPath = tessdataPath;
        this.languages = languages;
    }

    /**
     * @return recognised text, or null if the file is not a readable image or
     *         OCR failed (never an error message disguised as text).
     */
    public String extractText(File file) {
        try {
            BufferedImage image = ImageIO.read(file);
            if (image == null) {
                log.warn("OCR skipped: '{}' is not a supported image (PDF input is not supported yet)", file.getName());
                return null;
            }

            Tesseract tesseract = new Tesseract();
            tesseract.setDatapath(tessdataPath);
            tesseract.setLanguage(languages);
            return tesseract.doOCR(image);

        } catch (Throwable e) {
            // Throwable: Tess4J can fail with UnsatisfiedLinkError when native libs are missing
            log.error("OCR failed: {}", e.toString());
            return null;
        }
    }
}
