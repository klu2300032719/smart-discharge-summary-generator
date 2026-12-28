package com.example.discharge.ledger.web;

import com.example.discharge.ledger.domain.ActorRole;
import com.example.discharge.ledger.domain.ExtractionRun;
import com.example.discharge.ledger.domain.RunStatus;
import com.example.discharge.ledger.security.Actor;
import com.example.discharge.ledger.security.ActorGuard;
import com.example.discharge.ledger.service.CaseService;
import com.example.discharge.ledger.service.ExtractionService;
import com.example.discharge.ledger.web.dto.ExtractionDtos.RunResponse;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v2")
public class ExtractionController {

    private final ExtractionService extraction;
    private final CaseService cases;
    private final ActorGuard guard;

    public ExtractionController(ExtractionService extraction, CaseService cases, ActorGuard guard) {
        this.extraction = extraction;
        this.cases = cases;
        this.guard = guard;
    }

    /**
     * Proposes facts from a document's OCR text. Every resulting fact is UNVERIFIED (or FLAGGED if
     * grounding failed). 201 if the run completed, 502 if the extractor failed (run is recorded as FAILED).
     */
    @PostMapping("/cases/{caseId}/documents/{documentId}/extract")
    public ResponseEntity<RunResponse> extract(@PathVariable String caseId, @PathVariable String documentId,
                                               HttpServletRequest request) {
        Actor actor = guard.require(request, ActorRole.CLINICIAN, ActorRole.OPERATOR);
        cases.get(caseId);
        ExtractionRun run = extraction.extract(caseId, documentId, actor);
        HttpStatus status = run.getStatus() == RunStatus.COMPLETED ? HttpStatus.CREATED : HttpStatus.BAD_GATEWAY;
        return ResponseEntity.status(status).body(RunResponse.of(run));
    }

    @GetMapping("/cases/{caseId}/extraction-runs")
    public List<RunResponse> runs(@PathVariable String caseId, HttpServletRequest request) {
        guard.require(request, ActorRole.CLINICIAN, ActorRole.OPERATOR, ActorRole.VIEWER);
        cases.get(caseId);
        return extraction.runsForCase(caseId).stream().map(RunResponse::of).toList();
    }
}