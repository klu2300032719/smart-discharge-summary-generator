package com.example.discharge.ledger.service;

import com.example.discharge.ledger.domain.ClinicalFact;
import com.example.discharge.ledger.domain.DocumentPage;
import com.example.discharge.ledger.domain.ExtractionRun;
import com.example.discharge.ledger.domain.FactOrigin;
import com.example.discharge.ledger.domain.FactStatus;
import com.example.discharge.ledger.domain.OcrStatus;
import com.example.discharge.ledger.domain.RunStatus;
import com.example.discharge.ledger.domain.SourceDocument;
import com.example.discharge.ledger.extraction.ExtractionException;
import com.example.discharge.ledger.extraction.ExtractionOutput;
import com.example.discharge.ledger.extraction.FactExtractor;
import com.example.discharge.ledger.extraction.PageText;
import com.example.discharge.ledger.extraction.RawFact;
import com.example.discharge.ledger.repository.ExtractionRunRepository;
import com.example.discharge.ledger.security.Actor;
import com.example.discharge.ledger.web.ApiException;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Runs a FactExtractor over a document's OCR pages and stores the result in the ledger.
 *
 * Transaction layout (deliberate): the run row is committed first, the (slow, external) extractor is
 * called with NO open transaction, and facts + run completion are then written atomically. If anything
 * fails, no facts are saved and the run is marked FAILED in its own transaction.
 */
@Service
public class ExtractionService {

    private static final Logger log = LoggerFactory.getLogger(ExtractionService.class);

    private final FactExtractor extractor;
    private final DocumentService documents;
    private final ExtractionRunRepository runs;
    private final FactLedgerWriter writer;
    private final ConflictService conflicts;
    private final TransactionTemplate tx;
    private final TransactionTemplate txNew;
    private final boolean allowExternalLlm;

    public ExtractionService(FactExtractor extractor, DocumentService documents, ExtractionRunRepository runs,
                             FactLedgerWriter writer, ConflictService conflicts, PlatformTransactionManager tm,
                             @Value("${app.extraction.allow-external-llm:false}") boolean allowExternalLlm) {
        this.extractor = extractor;
        this.documents = documents;
        this.runs = runs;
        this.writer = writer;
        this.conflicts = conflicts;
        this.tx = new TransactionTemplate(tm);
        this.txNew = new TransactionTemplate(tm);
        this.txNew.setPropagationBehavior(TransactionTemplate.PROPAGATION_REQUIRES_NEW);
        this.allowExternalLlm = allowExternalLlm;
    }

    public ExtractionRun extract(String caseId, String documentId, Actor requester) {
        SourceDocument doc = documents.get(documentId);
        if (!doc.getCaseId().equals(caseId)) throw ApiException.notFound("Document");
        if (doc.getOcrStatus() != OcrStatus.COMPLETED) {
            throw ApiException.conflict("OCR_NOT_COMPLETED", "The document has no completed OCR text to extract from.");
        }
        if (extractor.isExternal()) {
            if (!allowExternalLlm) {
                throw ApiException.forbidden("External LLM extraction is disabled (app.extraction.allow-external-llm=false).");
            }
            if (!doc.isDeclaredSynthetic()) {
                throw ApiException.forbidden("This document was not declared synthetic; it will not be sent to an external service.");
            }
        }
        if (runs.existsByDocumentIdAndStatus(documentId, RunStatus.RUNNING)
                || runs.existsByDocumentIdAndStatus(documentId, RunStatus.COMPLETED)) {
            throw ApiException.conflict("ALREADY_EXTRACTED",
                    "This document already has a running or completed extraction. Facts are never overwritten.");
        }

        List<DocumentPage> pages = documents.pagesOf(documentId);
        List<PageText> texts = pages.stream().map(p -> new PageText(p.getPageNo(), p.getOcrText())).toList();

        Instant started = Instant.now().truncatedTo(ChronoUnit.MICROS);
        ExtractionRun run = new ExtractionRun();
        run.setId(UUID.randomUUID().toString());
        run.setCaseId(caseId);
        run.setDocumentId(documentId);
        run.setExtractor(extractor.id());
        run.setModel(extractor.model());
        run.setPromptVersion(extractor.promptVersion());
        run.setSchemaVersion(extractor.schemaVersion());
        run.setStatus(RunStatus.RUNNING);
        run.setStartedAt(started);
        run.setRequestedBy(requester.id());
        tx.executeWithoutResult(s -> runs.save(run));

        try {
            ExtractionOutput out = extractor.extract(texts); // no transaction open
            return tx.execute(s -> persist(run.getId(), caseId, documentId, out, started));
        } catch (ExtractionException e) {
            return fail(run.getId(), started, e.getMessage(), e.getRawResponse());
        } catch (RuntimeException e) {
            log.error("Extraction run {} failed unexpectedly", run.getId(), e);
            return fail(run.getId(), started, "Unexpected error (" + e.getClass().getSimpleName() + ").", null);
        }
    }

    private ExtractionRun persist(String runId, String caseId, String documentId, ExtractionOutput out, Instant started) {
        ExtractionRun run = runs.findById(runId).orElseThrow();
        Map<String, String> groups = new HashMap<>();
        int created = 0;
        int flagged = 0;
        for (RawFact rf : out.facts()) {
            String groupId = rf.groupKey() == null ? null
                    : groups.computeIfAbsent(rf.groupKey(), k -> UUID.randomUUID().toString());
            ClinicalFact f = writer.add(new FactLedgerWriter.NewFact(caseId, documentId, rf.type(), groupId,
                    rf.value(), rf.page(), rf.evidence(), rf.confidence(), FactOrigin.EXTRACTED, runId), Actor.SYSTEM);
            created++;
            if (f.getStatus() == FactStatus.FLAGGED) flagged++;
        }
        conflicts.refresh(caseId);
        run.setStatus(RunStatus.COMPLETED);
        run.setRawResponse(out.rawResponse());
        run.setFactsCreated(created);
        run.setFactsFlagged(flagged);
        finish(run, started);
        return runs.save(run);
    }

    private ExtractionRun fail(String runId, Instant started, String message, String raw) {
        return txNew.execute(s -> {
            ExtractionRun run = runs.findById(runId).orElseThrow();
            run.setStatus(RunStatus.FAILED);
            run.setErrorMessage(message == null ? "Extraction failed." : message.substring(0, Math.min(message.length(), 2000)));
            run.setRawResponse(raw);
            finish(run, started);
            return runs.save(run);
        });
    }

    private static void finish(ExtractionRun run, Instant started) {
        Instant end = Instant.now().truncatedTo(ChronoUnit.MICROS);
        run.setFinishedAt(end);
        run.setDurationMs(Duration.between(started, end).toMillis());
    }

    public List<ExtractionRun> runsForCase(String caseId) {
        return runs.findByCaseIdOrderByStartedAtAsc(caseId);
    }
}