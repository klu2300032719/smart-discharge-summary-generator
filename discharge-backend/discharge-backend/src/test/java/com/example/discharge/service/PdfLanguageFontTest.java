package com.example.discharge.service;

import static org.junit.jupiter.api.Assertions.*;

import com.example.discharge.model.PatientRecord;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Every project language must have an embeddable font (Malayalam was missing before Phase 0). */
class PdfLanguageFontTest {

    @TempDir
    Path dir;

    @ParameterizedTest
    @ValueSource(strings = {"en", "te", "hi", "ta", "kn", "ml", "pa", "ur", "mr", "bn", "gu"})
    void pdfIsGeneratedForEveryLanguage(String lang) throws Exception {
        PDFService service = new PDFService(dir.toString());
        PatientRecord r = new PatientRecord();
        r.setPatientName("Lang " + lang);
        r.setLanguage(lang);
        r.setGeneratedSummary("Summary text 500 mg");
        r.setMedicines("Medicine line");

        String path = service.generatePDF(r);

        assertFalse(path.startsWith("PDF Generation Error"), path);
        byte[] bytes = Files.readAllBytes(Path.of(path));
        assertTrue(bytes.length > 500);
        assertEquals("%PDF", new String(bytes, 0, 4));
    }
}
