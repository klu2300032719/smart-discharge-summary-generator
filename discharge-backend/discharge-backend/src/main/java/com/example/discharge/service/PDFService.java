package com.example.discharge.service;

import com.example.discharge.model.PatientRecord;
import com.itextpdf.io.font.PdfEncodings;
import com.itextpdf.kernel.font.PdfFont;
import com.itextpdf.kernel.font.PdfFontFactory;
import com.itextpdf.kernel.pdf.PdfWriter;
import com.itextpdf.kernel.pdf.PdfDocument;
import com.itextpdf.layout.Document;
import com.itextpdf.layout.element.Paragraph;
import com.itextpdf.layout.element.LineSeparator;
import com.itextpdf.kernel.pdf.canvas.draw.SolidLine;
import org.springframework.stereotype.Service;

import java.io.InputStream;

@Service
public class PDFService {

    public String generatePDF(PatientRecord record) {
        try {
            String filePath = "discharge_" + record.getPatientName() + ".pdf";

            PdfWriter writer = new PdfWriter(filePath);
            PdfDocument pdf = new PdfDocument(writer);
            Document document = new Document(pdf);

            // Load multilingual font based on selected language
            PdfFont font = loadFontByLanguage(record.getLanguage());
            document.setFont(font);

            // Clean markdown symbols before writing PDF
            String cleanSummary = cleanMarkdown(record.getGeneratedSummary());
            String cleanMedicines = cleanMarkdown(record.getMedicines());

            // HEADER
            document.add(new Paragraph("MEDICAL DISCHARGE SUMMARY")
                    .setFont(font)
                    .setBold()
                    .setFontSize(18));

            document.add(new LineSeparator(new SolidLine()));

            // PATIENT INFO
            document.add(new Paragraph("\nPatient Name: " + record.getPatientName())
                    .setFont(font)
                    .setBold());

            // SUMMARY
            document.add(new Paragraph("\nClinical Details & Course of Treatment:")
                    .setFont(font)
                    .setBold()
                    .setUnderline());

            document.add(new Paragraph(cleanSummary)
                    .setFont(font)
                    .setFontSize(11)
                    .setMultipliedLeading(1.5f));

            // MEDICINES
            if (cleanMedicines != null && !cleanMedicines.isEmpty()) {
                document.add(new Paragraph("\nPrescribed Medications:")
                        .setFont(font)
                        .setBold()
                        .setUnderline());

                document.add(new Paragraph(cleanMedicines)
                        .setFont(font)
                        .setFontSize(11)
                        .setMultipliedLeading(1.4f));
            }

            // FOOTER
            document.add(new Paragraph("\n\nDoctor Signature: __________________")
                    .setFont(font));

            document.add(new Paragraph("Hospital Seal: __________________")
                    .setFont(font));

            document.close();

            return filePath;

        } catch (Exception e) {
            e.printStackTrace();
            return "PDF Generation Error: " + e.getMessage();
        }
    }

    // Dynamic font loader
    private PdfFont loadFontByLanguage(String language) throws Exception {

        String fontPath = "fonts/NotoSans-Regular.ttf";

        if (language == null) {
            language = "english";
        }

        switch (language.toLowerCase()) {
            case "hi":
            case "hindi":
            case "mr":
            case "marathi":
                fontPath = "fonts/NotoSansDevanagari-Regular.ttf";
                break;

            case "te":
            case "telugu":
                fontPath = "fonts/NotoSansTelugu-Regular.ttf";
                break;

            case "ta":
            case "tamil":
                fontPath = "fonts/NotoSansTamil-Regular.ttf";
                break;

            case "kn":
            case "kannada":
                fontPath = "fonts/NotoSansKannada-Regular.ttf";
                break;

            case "ml":
            case "malayalam":
                fontPath = "fonts/NotoSansMalayalam-Regular.ttf";
                break;

            case "bn":
            case "bengali":
                fontPath = "fonts/NotoSansBengali-Regular.ttf";
                break;

            case "gu":
            case "gujarati":
                fontPath = "fonts/NotoSansGujarati-Regular.ttf";
                break;

            case "pa":
            case "punjabi":
                fontPath = "fonts/NotoSansGurmukhi-Regular.ttf";
                break;

            case "ur":
            case "urdu":
                fontPath = "fonts/NotoNaskhArabic-Regular.ttf";
                break;

            default:
                fontPath = "fonts/NotoSans-Regular.ttf";
                break;
        }

        InputStream fontStream = getClass()
                .getClassLoader()
                .getResourceAsStream(fontPath);

        if (fontStream == null) {
            throw new RuntimeException("Font file not found: " + fontPath);
        }

        byte[] fontBytes = fontStream.readAllBytes();

        return PdfFontFactory.createFont(
                fontBytes,
                PdfEncodings.IDENTITY_H,
                PdfFontFactory.EmbeddingStrategy.PREFER_EMBEDDED
        );
    }

    // Remove markdown symbols from AI summary
    private String cleanMarkdown(String text) {
        if (text == null) return "";

        return text
                .replace("**", "")
                .replace("*", "")
                .replace("#", "")
                .replace("`", "")
                .replace("_", "")
                .trim();
    }
}