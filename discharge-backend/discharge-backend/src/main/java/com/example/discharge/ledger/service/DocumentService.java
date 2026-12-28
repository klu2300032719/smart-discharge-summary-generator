package com.example.discharge.ledger.service;

import com.example.discharge.ledger.domain.*;
import com.example.discharge.ledger.ocr.DocumentTextExtractor;
import com.example.discharge.ledger.ocr.DocumentTextExtractor.ExtractionFailure;
import com.example.discharge.ledger.ocr.OcrPage;
import com.example.discharge.ledger.ocr.PageOcrEngine;
import com.example.discharge.ledger.repository.DocumentPageRepository;
import com.example.discharge.ledger.repository.PatientCaseRepository;
import com.example.discharge.ledger.repository.SourceDocumentRepository;
import com.example.discharge.ledger.security.Actor;
import com.example.discharge.ledger.web.ApiException;
import com.example.discharge.service.FileStorage;
import com.example.discharge.util.LanguageSupport;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * Registers source documents and reads them page by page. The original bytes are stored untouched;
 * page text is stored verbatim and never edited.
 */
@Service
public class DocumentService {

    private static final Logger log = LoggerFactory.getLogger(DocumentService.class);
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Pattern LANG_PATTERN = Pattern.compile("^[a-z]{3}(\\+[a-z]{3}){0,3}$");

    private final PatientCaseRepository cases;
    private final SourceDocumentRepository docs;
    private final DocumentPageRepository pages;
    private final FileStorage storage;
    private final PageOcrEngine ocr;
    private final DocumentTextExtractor extractor;
    private final TransactionTemplate tx;
    private final long maxBytes;
    private final String defaultLanguages;

    public DocumentService(PatientCaseRepository cases, SourceDocumentRepository docs, DocumentPageRepository pages,
                           FileStorage storage, PageOcrEngine ocr, DocumentTextExtractor extractor,
                           PlatformTransactionManager txManager,
                           @Value("${app.ledger.max-upload-bytes:20971520}") long maxBytes,
                           @Value("${app.ocr.languages:eng}") String defaultLanguages) {
        this.cases = cases;
        this.docs = docs;
        this.pages = pages;
        this.storage = storage;
        this.ocr = ocr;
        this.extractor = extractor;
        this.tx = new TransactionTemplate(txManager);
        this.maxBytes = maxBytes;
        this.defaultLanguages = defaultLanguages;
    }

    public SourceDocument register(String caseId, byte[] bytes, String originalName, DocumentType type,
                                   String ocrLanguages, boolean declaredSynthetic, Actor actor) {
        if (!cases.existsById(caseId)) throw ApiException.notFound("Case");
        if (bytes == null || bytes.length == 0) throw ApiException.badRequest("The uploaded file is empty.");
        if (bytes.length > maxBytes) {
            throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "FILE_TOO_LARGE", "The uploaded file is too large.");
        }
        DocumentTextExtractor.Kind kind = DocumentTextExtractor.detect(bytes);
        if (kind == null) {
            throw new ApiException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "UNSUPPORTED_FILE",
                    "Only PDF and image files (PNG, JPEG, BMP, GIF, TIFF) are supported.");
        }
        String languages = resolveLanguages(ocrLanguages);

        String sha = sha256(bytes);
        Optional<SourceDocument> existing = docs.findByCaseIdAndSha256(caseId, sha);
        if (existing.isPresent()) {
            throw ApiException.conflict("DUPLICATE_DOCUMENT",
                    "This exact document is already registered in the case: " + existing.get().getId());
        }

        String uri = store(bytes);

        SourceDocument d = new SourceDocument();
        d.setId(UUID.randomUUID().toString());
        d.setCaseId(caseId);
        d.setOriginalFileName(sanitizeFileName(originalName));
        d.setMediaType(kind == DocumentTextExtractor.Kind.PDF ? "application/pdf" : "image/*");
        d.setSha256(sha);
        d.setSizeBytes(bytes.length);
        d.setStorageUri(uri);
        d.setDocumentType(type == null ? DocumentType.PRESCRIPTION : type);
        d.setOcrStatus(OcrStatus.PENDING);
        d.setOcrLanguages(languages);
        d.setDeclaredSynthetic(declaredSynthetic);
        d.setRegisteredAt(Instant.now());
        d.setRegisteredBy(actor.id());
        try {
            tx.executeWithoutResult(s -> docs.saveAndFlush(d));
        } catch (DataIntegrityViolationException e) {
            throw ApiException.conflict("DUPLICATE_DOCUMENT", "This exact document is already registered in the case.");
        }

        return runOcr(d.getId(), bytes, kind, languages);
    }

    /** Re-run OCR for a document whose OCR previously failed (or never finished). Pages are never overwritten. */
    public SourceDocument retryOcr(String documentId) {
        SourceDocument d = get(documentId);
        if (d.getOcrStatus() == OcrStatus.COMPLETED) {
            throw ApiException.conflict("OCR_ALREADY_COMPLETED", "OCR already completed; stored pages are immutable.");
        }
        byte[] bytes;
        try {
            bytes = storage.read(d.getStorageUri());
        } catch (RuntimeException e) {
            throw ApiException.unavailable("STORAGE_READ_FAILED", "The stored document could not be read.");
        }
        DocumentTextExtractor.Kind kind = DocumentTextExtractor.detect(bytes);
        if (kind == null) throw ApiException.badRequest("Stored document has an unsupported format.");
        return runOcr(documentId, bytes, kind, d.getOcrLanguages());
    }

    private SourceDocument runOcr(String documentId, byte[] bytes, DocumentTextExtractor.Kind kind, String languages) {
        List<OcrPage> result = null;
        String error = null;
        try {
            result = extractor.extract(bytes, kind, languages);
        } catch (ExtractionFailure e) {
            error = e.getMessage();
        } catch (Throwable e) { // native OCR libraries can fail with Errors
            log.error("OCR failed for document {}: {}", documentId, e.toString());
            error = "OCR failed (" + e.getClass().getSimpleName() + ").";
        }
        final List<OcrPage> finalPages = result;
        final String finalError = error;
        return tx.execute(s -> {
            SourceDocument d = docs.findById(documentId).orElseThrow();
            if (finalPages == null) {
                d.setOcrStatus(OcrStatus.FAILED);
                d.setOcrError(truncate(finalError, 2000));
                return docs.save(d);
            }
            Instant now = Instant.now();
            int no = 1;
            for (OcrPage p : finalPages) {
                DocumentPage dp = new DocumentPage();
                dp.setId(UUID.randomUUID().toString());
                dp.setDocumentId(documentId);
                dp.setPageNo(no++);
                dp.setOcrText(p.text());
                dp.setOcrMeanConfidence(p.meanConfidence());
                dp.setOcrEngine(p.engine());
                dp.setOcrLanguages(languages);
                dp.setLineSpans(p.lines().isEmpty() ? null : JSON.writeValueAsString(p.lines()));
                dp.setCreatedAt(now);
                pages.save(dp);
            }
            Set<String> engines = finalPages.stream().map(OcrPage::engine).collect(Collectors.toCollection(LinkedHashSet::new));
            d.setPageCount(finalPages.size());
            d.setOcrEngine(String.join(",", engines));
            d.setOcrStatus(OcrStatus.COMPLETED);
            d.setOcrError(null);
            return docs.save(d);
        });
    }

    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    public SourceDocument get(String documentId) {
        return docs.findById(documentId).orElseThrow(() -> ApiException.notFound("Document"));
    }

    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    public List<SourceDocument> listForCase(String caseId) {
        if (!cases.existsById(caseId)) throw ApiException.notFound("Case");
        return docs.findByCaseIdOrderByRegisteredAtAsc(caseId);
    }

    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    public List<DocumentPage> pagesOf(String documentId) {
        return pages.findByDocumentIdOrderByPageNoAsc(documentId);
    }

    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    public DocumentPage page(String documentId, int pageNo) {
        get(documentId);
        return pages.findByDocumentIdAndPageNo(documentId, pageNo).orElseThrow(() -> ApiException.notFound("Page"));
    }

    // ---------------------------------------------------------------- helpers

    private String resolveLanguages(String requested) {
        String langs = (requested == null || requested.isBlank()) ? defaultLanguages : requested.trim().toLowerCase();
        if (!LANG_PATTERN.matcher(langs).matches()) {
            throw ApiException.badRequest("ocrLanguages must look like 'eng' or 'eng+tel'.");
        }
        Set<String> known = LanguageSupport.knownTesseractCodes();
        for (String code : langs.split("\\+")) {
            if (!known.contains(code)) throw ApiException.badRequest("Unsupported OCR language: " + code);
        }
        if (!ocr.supports(langs)) {
            throw ApiException.badRequest("OCR language data is not installed for: " + langs);
        }
        return langs;
    }

    private String store(byte[] bytes) {
        File tmp = null;
        try {
            tmp = File.createTempFile("ledger_", ".bin");
            Files.write(tmp.toPath(), bytes);
            return storage.upload(tmp);
        } catch (IOException e) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "STORAGE_FAILED", "The document could not be stored.", e);
        } finally {
            if (tmp != null && !tmp.delete()) tmp.deleteOnExit();
        }
    }

    static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** Keep only the base name and safe characters (file names can contain personal data: treat with care). */
    static String sanitizeFileName(String name) {
        if (name == null || name.isBlank()) return null;
        String base = name.replace('\\', '/');
        base = base.substring(base.lastIndexOf('/') + 1);
        base = base.replaceAll("[^\\p{L}\\p{N} ._-]", "_");
        if (base.length() > 255) base = base.substring(base.length() - 255);
        return base.isBlank() ? null : base;
    }

    private static String truncate(String s, int max) {
        return s == null ? null : (s.length() <= max ? s : s.substring(0, max));
    }
}
