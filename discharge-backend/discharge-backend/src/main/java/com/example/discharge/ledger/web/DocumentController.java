package com.example.discharge.ledger.web;

import com.example.discharge.ledger.domain.ActorRole;
import com.example.discharge.ledger.domain.DocumentType;
import com.example.discharge.ledger.domain.SourceDocument;
import com.example.discharge.ledger.security.Actor;
import com.example.discharge.ledger.security.ActorGuard;
import com.example.discharge.ledger.service.DocumentService;
import com.example.discharge.ledger.web.dto.DocumentDtos.DocumentResponse;
import com.example.discharge.ledger.web.dto.DocumentDtos.PageResponse;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.List;
import java.util.Locale;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v2")
public class DocumentController {

    private final DocumentService documents;
    private final ActorGuard guard;

    public DocumentController(DocumentService documents, ActorGuard guard) {
        this.documents = documents;
        this.guard = guard;
    }

    /**
     * Register and read a document. declaredSynthetic must be set to true by the uploader to confirm
     * that the document contains no real patient data (required before any external LLM may see it).
     */
    @PostMapping(value = "/cases/{caseId}/documents", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<DocumentResponse> register(
            @PathVariable String caseId,
            @RequestParam("file") MultipartFile file,
            @RequestParam(defaultValue = "PRESCRIPTION") String documentType,
            @RequestParam(required = false) String ocrLanguages,
            @RequestParam(defaultValue = "false") boolean declaredSynthetic,
            HttpServletRequest request) throws IOException {
        Actor actor = guard.require(request, ActorRole.CLINICIAN, ActorRole.OPERATOR);
        DocumentType type;
        try {
            type = DocumentType.valueOf(documentType.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest("Unknown documentType: " + documentType);
        }
        SourceDocument d = documents.register(caseId, file.getBytes(), file.getOriginalFilename(), type,
                ocrLanguages, declaredSynthetic, actor);
        return ResponseEntity.status(HttpStatus.CREATED).body(DocumentResponse.of(d, documents.pagesOf(d.getId())));
    }

    @GetMapping("/cases/{caseId}/documents")
    public List<DocumentResponse> list(@PathVariable String caseId, HttpServletRequest request) {
        guard.require(request, ActorRole.CLINICIAN, ActorRole.OPERATOR, ActorRole.VIEWER);
        return documents.listForCase(caseId).stream()
                .map(d -> DocumentResponse.of(d, documents.pagesOf(d.getId()))).toList();
    }

    @GetMapping("/documents/{documentId}")
    public DocumentResponse get(@PathVariable String documentId, HttpServletRequest request) {
        guard.require(request, ActorRole.CLINICIAN, ActorRole.OPERATOR, ActorRole.VIEWER);
        SourceDocument d = documents.get(documentId);
        return DocumentResponse.of(d, documents.pagesOf(documentId));
    }

    @GetMapping("/documents/{documentId}/pages/{pageNo}")
    public PageResponse page(@PathVariable String documentId, @PathVariable int pageNo, HttpServletRequest request) {
        guard.require(request, ActorRole.CLINICIAN, ActorRole.OPERATOR, ActorRole.VIEWER);
        return PageResponse.of(documents.page(documentId, pageNo));
    }

    @PostMapping("/documents/{documentId}/ocr")
    public DocumentResponse retryOcr(@PathVariable String documentId, HttpServletRequest request) {
        guard.require(request, ActorRole.CLINICIAN, ActorRole.OPERATOR);
        SourceDocument d = documents.retryOcr(documentId);
        return DocumentResponse.of(d, documents.pagesOf(documentId));
    }
}
