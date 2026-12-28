package com.example.discharge.ledger;

import static com.example.discharge.ledger.TestApi.as;
import static com.example.discharge.ledger.TestApi.createCase;
import static com.example.discharge.ledger.TestApi.field;
import static com.example.discharge.ledger.TestApi.upload;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.discharge.ledger.ocr.SyntheticImages;
import com.example.discharge.ledger.ocr.TesseractPageOcr;
import com.example.discharge.service.FileStorage;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;

/** Document registration and page-by-page reading (step 1c). Synthetic documents only. */
@SpringBootTest
@AutoConfigureMockMvc
class DocumentApiTest {

    static final boolean TESSERACT = new TesseractPageOcr("C:/Program Files/Tesseract-OCR/tessdata").supports("eng");

    @Autowired MockMvc mvc;
    @Autowired FileStorage storage;

    // ------------------------------------------------------------ synthetic document builders

    static byte[] textPdf(String... pageTexts) throws Exception {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            for (String text : pageTexts) {
                PDPage page = new PDPage(PDRectangle.A4);
                doc.addPage(page);
                try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                    cs.beginText();
                    cs.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 14);
                    cs.newLineAtOffset(50, 750);
                    cs.showText(text);
                    cs.endText();
                }
            }
            doc.save(out);
            return out.toByteArray();
        }
    }

    static byte[] scannedPdf(BufferedImage image) throws Exception {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage(PDRectangle.A4);
            doc.addPage(page);
            PDImageXObject img = LosslessFactory.createFromImage(doc, image);
            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                float w = page.getMediaBox().getWidth();
                cs.drawImage(img, 0, page.getMediaBox().getHeight() - w * image.getHeight() / image.getWidth(),
                        w, w * image.getHeight() / image.getWidth());
            }
            doc.save(out);
            return out.toByteArray();
        }
    }

    static byte[] encryptedPdf() throws Exception {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            doc.addPage(new PDPage());
            StandardProtectionPolicy p = new StandardProtectionPolicy("owner-pw", "user-pw", new AccessPermission());
            p.setEncryptionKeyLength(128);
            doc.protect(p);
            doc.save(out);
            return out.toByteArray();
        }
    }

    // ------------------------------------------------------------ tests

    @Test
    void imageIsRegisteredStoredUnmodifiedAndReadWithConfidence() throws Exception {
        assumeTrue(TESSERACT, "Tesseract eng data not installed");
        String caseId = createCase(mvc);
        byte[] png = SyntheticImages.png(SyntheticImages.render("SYNTHETIC SAMPLE", "Tab Paracetamol 500 mg twice daily"));

        String body = mvc.perform(as(upload(caseId, png, "../../evil\\synthetic_rx.png", "image/png"), "OPERATOR"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.ocrStatus").value("COMPLETED"))
                .andExpect(jsonPath("$.pageCount").value(1))
                .andExpect(jsonPath("$.fileName").value("synthetic_rx.png")) // path parts stripped
                .andExpect(jsonPath("$.declaredSynthetic").value(true))
                .andExpect(jsonPath("$.ocrLanguages").value("eng"))
                .andExpect(jsonPath("$.pages[0].ocrEngine").value(org.hamcrest.Matchers.startsWith("tesseract")))
                .andReturn().getResponse().getContentAsString();
        String docId = field(body, "documentId");

        // sha256 matches the uploaded bytes; stored bytes are identical to the upload
        assertEquals(sha(png), field(body, "sha256"));
        String uri = jdbcStorageUri(docId);
        assertArrayEquals(png, storage.read(uri));

        mvc.perform(as(get("/api/v2/documents/" + docId + "/pages/1"), "VIEWER"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.text").value(org.hamcrest.Matchers.containsStringIgnoringCase("paracetamol")))
                .andExpect(jsonPath("$.meanConfidence").isNumber())
                .andExpect(jsonPath("$.lineSpans[0].start").value(0));
    }

    @Test
    void textLayerPdfUsesEmbeddedTextPageByPageWithoutOcr() throws Exception {
        String caseId = createCase(mvc);
        byte[] pdf = textPdf("Page one synthetic: Tab Metformin 500 mg twice daily after food",
                "Page two synthetic: Review after seven days");

        mvc.perform(as(upload(caseId, pdf, "rx.pdf", "application/pdf"), "OPERATOR"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.ocrStatus").value("COMPLETED"))
                .andExpect(jsonPath("$.pageCount").value(2))
                .andExpect(jsonPath("$.mediaType").value("application/pdf"))
                .andExpect(jsonPath("$.ocrEngine").value("pdfbox-text"))
                .andExpect(jsonPath("$.pages[1].pageNo").value(2));

        String docId = field(mvc.perform(as(get("/api/v2/cases/" + caseId + "/documents"), "VIEWER"))
                .andReturn().getResponse().getContentAsString(), "documentId");
        mvc.perform(as(get("/api/v2/documents/" + docId + "/pages/2"), "VIEWER"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.text").value("Page two synthetic: Review after seven days"))
                .andExpect(jsonPath("$.meanConfidence").doesNotExist());
        mvc.perform(as(get("/api/v2/documents/" + docId + "/pages/3"), "VIEWER")).andExpect(status().isNotFound());
    }

    @Test
    void scannedPdfPagesAreRenderedAndOcrd() throws Exception {
        assumeTrue(TESSERACT, "Tesseract eng data not installed");
        String caseId = createCase(mvc);
        byte[] pdf = scannedPdf(SyntheticImages.render("SYNTHETIC SCAN", "Cap Amoxicillin 250 mg three times daily"));

        String body = mvc.perform(as(upload(caseId, pdf, "scan.pdf", "application/pdf"), "OPERATOR"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.ocrStatus").value("COMPLETED"))
                .andExpect(jsonPath("$.pages[0].ocrEngine").value(org.hamcrest.Matchers.startsWith("tesseract")))
                .andReturn().getResponse().getContentAsString();
        mvc.perform(as(get("/api/v2/documents/" + field(body, "documentId") + "/pages/1"), "VIEWER"))
                .andExpect(jsonPath("$.text").value(org.hamcrest.Matchers.containsStringIgnoringCase("amoxicillin")));
    }

    @Test
    void duplicateDocumentInSameCaseIsRejectedButAllowedInAnotherCase() throws Exception {
        byte[] pdf = textPdf("Duplicate test synthetic document with enough text");
        String c1 = createCase(mvc);
        String c2 = createCase(mvc);
        mvc.perform(as(upload(c1, pdf, "a.pdf", "application/pdf"), "OPERATOR")).andExpect(status().isCreated());
        mvc.perform(as(upload(c1, pdf, "b.pdf", "application/pdf"), "OPERATOR"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.error").value("DUPLICATE_DOCUMENT"));
        mvc.perform(as(upload(c2, pdf, "a.pdf", "application/pdf"), "OPERATOR")).andExpect(status().isCreated());
    }

    @Test
    void rejectsUnsupportedEmptyAndMislabelledFiles() throws Exception {
        String caseId = createCase(mvc);
        mvc.perform(as(upload(caseId, "plain text, not an image".getBytes(), "x.png", "image/png"), "OPERATOR"))
                .andExpect(status().isUnsupportedMediaType());
        mvc.perform(as(upload(caseId, new byte[0], "x.png", "image/png"), "OPERATOR"))
                .andExpect(status().isBadRequest());
        mvc.perform(as(upload("no-such-case", textPdf("synthetic text for missing case"), "x.pdf", "application/pdf"), "OPERATOR"))
                .andExpect(status().isNotFound());
    }

    @Test
    void validatesOcrLanguagesAndDocumentType() throws Exception {
        String caseId = createCase(mvc);
        byte[] pdf = textPdf("Language validation synthetic document text");
        mvc.perform(as(upload(caseId, pdf, "x.pdf", "application/pdf").param("ocrLanguages", "eng; rm -rf"), "OPERATOR"))
                .andExpect(status().isBadRequest());
        mvc.perform(as(upload(caseId, pdf, "x.pdf", "application/pdf").param("ocrLanguages", "xyz"), "OPERATOR"))
                .andExpect(status().isBadRequest());
        mvc.perform(as(upload(caseId, pdf, "x.pdf", "application/pdf").param("documentType", "NOPE"), "OPERATOR"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void failedReadingIsRecordedOnTheDocumentAndRetryDoesNotInventText() throws Exception {
        String caseId = createCase(mvc);
        String body = mvc.perform(as(upload(caseId, encryptedPdf(), "locked.pdf", "application/pdf"), "OPERATOR"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.ocrStatus").value("FAILED"))
                .andExpect(jsonPath("$.ocrError").value(org.hamcrest.Matchers.containsString("encrypted")))
                .andExpect(jsonPath("$.pageCount").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        String docId = field(body, "documentId");

        mvc.perform(as(post("/api/v2/documents/" + docId + "/ocr"), "OPERATOR"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.ocrStatus").value("FAILED"));
        mvc.perform(as(get("/api/v2/documents/" + docId + "/pages/1"), "VIEWER")).andExpect(status().isNotFound());
    }

    @Test
    void completedDocumentsCannotBeReOcrd() throws Exception {
        String caseId = createCase(mvc);
        String body = mvc.perform(as(upload(caseId, textPdf("Immutable pages synthetic text here"), "i.pdf", "application/pdf"), "OPERATOR"))
                .andReturn().getResponse().getContentAsString();
        mvc.perform(as(post("/api/v2/documents/" + field(body, "documentId") + "/ocr"), "OPERATOR"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.error").value("OCR_ALREADY_COMPLETED"));
    }

    @Test
    void tooManyPagesFailsInsteadOfPartiallyReading() throws Exception {
        String caseId = createCase(mvc);
        String[] pages = new String[31];
        java.util.Arrays.fill(pages, "Synthetic page with enough characters to count as text");
        mvc.perform(as(upload(caseId, textPdf(pages), "big.pdf", "application/pdf"), "OPERATOR"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.ocrStatus").value("FAILED"))
                .andExpect(jsonPath("$.ocrError").value(org.hamcrest.Matchers.containsString("limit")));
    }

    @Test
    void rolesAreEnforced() throws Exception {
        String caseId = createCase(mvc);
        byte[] pdf = textPdf("Role test synthetic document text content");
        mvc.perform(as(upload(caseId, pdf, "x.pdf", "application/pdf"), "VIEWER")).andExpect(status().isForbidden());
        mvc.perform(upload(caseId, pdf, "x.pdf", "application/pdf")).andExpect(status().isUnauthorized());
        mvc.perform(as(upload(caseId, pdf, "x.pdf", "application/pdf"), "OPERATOR")).andExpect(status().isCreated());
    }

    // ------------------------------------------------------------ helpers

    @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;

    String jdbcStorageUri(String docId) {
        return jdbc.queryForObject("SELECT storage_uri FROM source_document WHERE id = ?", String.class, docId);
    }

    static String sha(byte[] b) throws Exception {
        return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(b));
    }
}
