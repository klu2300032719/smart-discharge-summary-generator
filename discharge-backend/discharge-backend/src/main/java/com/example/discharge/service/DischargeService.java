package com.example.discharge.service;

import com.example.discharge.model.PatientRecord;
import com.example.discharge.repository.PatientRepository;
import com.example.discharge.exception.ProcessingException;
import com.example.discharge.util.LanguageSupport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.io.File;
import java.nio.file.Files;

@Service
public class DischargeService {

    private static final Logger log = LoggerFactory.getLogger(DischargeService.class);

    private final OCRService ocrService;
    private final AIService aiService;
    private final PatientRepository repository;
    private final PDFService pdfService;
    private final FileStorage fileStorage;
    private final CloudTextExtractor cloudTextExtractor;

    public DischargeService(OCRService ocrService,
                            AIService aiService,
                            PatientRepository repository,
                            PDFService pdfService,
                            FileStorage fileStorage,
                            CloudTextExtractor cloudTextExtractor) {

        this.ocrService = ocrService;
        this.aiService = aiService;
        this.repository = repository;
        this.pdfService = pdfService;
        this.fileStorage = fileStorage;
        this.cloudTextExtractor = cloudTextExtractor;
    }

    public String processFile(String patientName, File file, String language) {

        try {
            // Safe values
            String safePatientName = cleanText(
                    patientName == null || patientName.isBlank()
                            ? "Patient"
                            : patientName.trim()
            );

            String selectedLanguage =
                    language == null || language.isBlank()
                            ? "english"
                            : language.trim().toLowerCase();

            // 1. Store the source document (local by default, S3 if configured)
            String storedUri = fileStorage.upload(file);
            log.info("Source document stored");

            // 2. Optional cloud OCR (disabled by default)
            String rawText = cloudTextExtractor.extractText(
                    Files.readAllBytes(file.toPath())
            );

            // Fallback / default: local Tesseract
            if (rawText == null || rawText.isBlank()) {
                log.info("Using local Tesseract OCR");
                rawText = ocrService.extractText(file);
            }

            if (rawText == null || rawText.isBlank()) {
                throw new ProcessingException(HttpStatus.UNPROCESSABLE_ENTITY,
                        "No text could be extracted from the file. Upload a clear image (PNG/JPG).");
            }

            // 3. Generate English summary
            String summary = aiService.generateSummary(rawText);
            summary = cleanMarkdown(summary);

            // 4. Extract medicines
            String medicines = aiService.extractMedicines(rawText);
            medicines = cleanMarkdown(medicines);

            // 5. Translate if selected language is not English
            String finalSummary = summary;
            String finalMedicines = medicines;

            if (!LanguageSupport.isEnglish(selectedLanguage)) {
                finalSummary = aiService.translateSummary(summary, selectedLanguage);
                finalMedicines = aiService.translateSummary(medicines, selectedLanguage);

                finalSummary = cleanMarkdown(finalSummary);
                finalMedicines = cleanMarkdown(finalMedicines);
            }

            // 6. Add patient name inside summary
            finalSummary = addPatientNameToSummary(
                    safePatientName,
                    finalSummary,
                    selectedLanguage
            );

            // 7. Save record
            PatientRecord record = new PatientRecord();
            record.setPatientName(safePatientName);
            record.setRawText(rawText);
            record.setGeneratedSummary(finalSummary);
            record.setMedicines(finalMedicines);
            record.setLanguage(selectedLanguage);

            // Optional if entity has fileUrl field
            // record.setFileUrl(s3Url);

            repository.save(record);

            // 8. Generate PDF
            pdfService.generatePDF(record);

            // 9. Return final summary to frontend
            return finalSummary;

        } catch (ProcessingException e) {
            throw e;
        } catch (Exception e) {
            log.error("Processing failed", e);
            throw new ProcessingException(HttpStatus.INTERNAL_SERVER_ERROR,
                    "Error processing file.", e);
        }
    }

    public String chat(String question) {

        PatientRecord record = repository.findTopByOrderByIdDesc();

        if (record == null) {
            return "Please upload discharge report first.";
        }

        return aiService.chatWithGroq(record.getGeneratedSummary(), question);
    }

    public String reminder() {

        PatientRecord record = repository.findTopByOrderByIdDesc();

        if (record == null) {
            return "No record found.";
        }

        return aiService.generateReminder(record.getGeneratedSummary());
    }

    private String addPatientNameToSummary(String patientName, String summary, String language) {

        if (summary == null) {
            summary = "";
        }

        String lowerSummary = summary.toLowerCase();

        // Avoid adding duplicate patient name if already present
        if (lowerSummary.contains(patientName.toLowerCase())) {
            return summary;
        }

        switch (language == null ? "english" : language.toLowerCase()) {
            case "telugu":
            case "te":
                return "రోగి పేరు: " + patientName + "\n\n" + summary;

            case "hindi":
            case "hi":
                return "रोगी का नाम: " + patientName + "\n\n" + summary;

            case "tamil":
            case "ta":
                return "நோயாளி பெயர்: " + patientName + "\n\n" + summary;

            case "kannada":
            case "kn":
                return "ರೋಗಿಯ ಹೆಸರು: " + patientName + "\n\n" + summary;

            case "malayalam":
            case "ml":
                return "രോഗിയുടെ പേര്: " + patientName + "\n\n" + summary;

            case "marathi":
            case "mr":
                return "रुग्णाचे नाव: " + patientName + "\n\n" + summary;

            case "bengali":
            case "bn":
                return "রোগীর নাম: " + patientName + "\n\n" + summary;

            case "gujarati":
            case "gu":
                return "દર્દીનું નામ: " + patientName + "\n\n" + summary;

            case "punjabi":
            case "pa":
                return "ਮਰੀਜ਼ ਦਾ ਨਾਮ: " + patientName + "\n\n" + summary;

            case "urdu":
            case "ur":
                return "مریض کا نام: " + patientName + "\n\n" + summary;

            default:
                return "Patient Name: " + patientName + "\n\n" + summary;
        }
    }

    private String cleanMarkdown(String text) {
        if (text == null) {
            return "";
        }

        return text
                .replace("**", "")
                .replace("*", "")
                .replace("#", "")
                .replace("`", "")
                .replace("_", "")
                .replace("+","")
                .trim();
    }

    private String cleanText(String text) {
        if (text == null) {
            return "";
        }

        return text
                .replace("**", "")
                .replace("*", "")
                .replace("#", "")
                .replace("`", "")
                .replace("_", "")
                .replace("+","")
                .trim();
    }
}