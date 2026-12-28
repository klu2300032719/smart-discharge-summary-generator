package com.example.discharge.ledger.web.dto;

import com.example.discharge.ledger.domain.DocumentPage;
import com.example.discharge.ledger.domain.SourceDocument;
import java.time.Instant;
import java.util.List;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

public final class DocumentDtos {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private DocumentDtos() {}

    public record PageSummary(int pageNo, String ocrEngine, Double meanConfidence, int characters) {
        public static PageSummary of(DocumentPage p) {
            return new PageSummary(p.getPageNo(), p.getOcrEngine(), p.getOcrMeanConfidence(), p.getOcrText().length());
        }
    }

    public record DocumentResponse(String documentId, String caseId, String fileName, String mediaType, String sha256,
                                   long sizeBytes, String documentType, Integer pageCount, String ocrEngine,
                                   String ocrLanguages, String ocrStatus, String ocrError, boolean declaredSynthetic,
                                   Instant registeredAt, String registeredBy, List<PageSummary> pages) {
        public static DocumentResponse of(SourceDocument d, List<DocumentPage> pages) {
            return new DocumentResponse(d.getId(), d.getCaseId(), d.getOriginalFileName(), d.getMediaType(), d.getSha256(),
                    d.getSizeBytes(), d.getDocumentType().name(), d.getPageCount(), d.getOcrEngine(),
                    d.getOcrLanguages(), d.getOcrStatus().name(), d.getOcrError(), d.isDeclaredSynthetic(),
                    d.getRegisteredAt(), d.getRegisteredBy(), pages.stream().map(PageSummary::of).toList());
        }
    }

    public record PageResponse(String documentId, int pageNo, String text, Double meanConfidence, String ocrEngine,
                               String ocrLanguages, JsonNode lineSpans) {
        public static PageResponse of(DocumentPage p) {
            JsonNode spans = p.getLineSpans() == null ? null : JSON.readTree(p.getLineSpans());
            return new PageResponse(p.getDocumentId(), p.getPageNo(), p.getOcrText(), p.getOcrMeanConfidence(),
                    p.getOcrEngine(), p.getOcrLanguages(), spans);
        }
    }
}
