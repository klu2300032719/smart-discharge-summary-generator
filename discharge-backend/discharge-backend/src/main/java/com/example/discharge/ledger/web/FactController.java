package com.example.discharge.ledger.web;

import com.example.discharge.ledger.domain.ActorRole;
import com.example.discharge.ledger.domain.ClinicalFact;
import com.example.discharge.ledger.domain.FactRevision;
import com.example.discharge.ledger.domain.FactStatus;
import com.example.discharge.ledger.domain.FactType;
import com.example.discharge.ledger.security.Actor;
import com.example.discharge.ledger.security.ActorGuard;
import com.example.discharge.ledger.service.CaseService;
import com.example.discharge.ledger.service.FactService;
import com.example.discharge.ledger.web.dto.FactDtos.*;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Locale;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * Review of ledger facts. Only a CLINICIAN may approve, reject, correct, reopen or add facts.
 * There is intentionally no DELETE: facts are never removed.
 */
@RestController
@RequestMapping("/api/v2")
public class FactController {

    private final FactService service;
    private final CaseService cases;
    private final ActorGuard guard;

    public FactController(FactService service, CaseService cases, ActorGuard guard) {
        this.service = service;
        this.cases = cases;
        this.guard = guard;
    }

    @GetMapping("/cases/{caseId}/facts")
    public List<FactResponse> list(@PathVariable String caseId,
                                   @RequestParam(required = false) String status,
                                   @RequestParam(required = false) String factType,
                                   @RequestParam(required = false) String documentId,
                                   HttpServletRequest request) {
        guard.require(request, ActorRole.CLINICIAN, ActorRole.OPERATOR, ActorRole.VIEWER);
        cases.get(caseId);
        return service.list(caseId, parse(FactStatus.class, status), parse(FactType.class, factType), documentId)
                .stream().map(FactResponse::of).toList();
    }

    @GetMapping("/facts/{factId}")
    public FactDetail get(@PathVariable String factId, HttpServletRequest request) {
        guard.require(request, ActorRole.CLINICIAN, ActorRole.OPERATOR, ActorRole.VIEWER);
        ClinicalFact f = service.get(factId);
        List<FactRevision> history = service.history(factId);
        return new FactDetail(FactResponse.of(f), history.stream().map(RevisionResponse::of).toList(),
                FactService.chainIsValid(history));
    }

    @PostMapping("/cases/{caseId}/facts")
    public ResponseEntity<FactResponse> addManual(@PathVariable String caseId, @RequestBody ManualFactRequest body,
                                                  HttpServletRequest request) {
        Actor actor = guard.require(request, ActorRole.CLINICIAN);
        cases.get(caseId);
        if (body == null || body.documentId() == null || body.pageNo() == null || body.factType() == null) {
            throw ApiException.badRequest("documentId, pageNo, factType, value and evidence are required.");
        }
        FactType type = parse(FactType.class, body.factType());
        ClinicalFact f = service.addManual(caseId, body.documentId(), body.pageNo(), type, body.groupId(),
                body.value(), body.evidence(), actor);
        return ResponseEntity.status(HttpStatus.CREATED).body(FactResponse.of(f));
    }

    @PostMapping("/facts/{factId}/approve")
    public FactResponse approve(@PathVariable String factId, @RequestBody ReviewRequest body, HttpServletRequest request) {
        Actor actor = guard.require(request, ActorRole.CLINICIAN);
        return FactResponse.of(service.approve(factId, body.expectedVersion(), body.reason(), actor));
    }

    @PostMapping("/facts/{factId}/reject")
    public FactResponse reject(@PathVariable String factId, @RequestBody ReviewRequest body, HttpServletRequest request) {
        Actor actor = guard.require(request, ActorRole.CLINICIAN);
        return FactResponse.of(service.reject(factId, body.expectedVersion(), body.reason(), actor));
    }

    @PostMapping("/facts/{factId}/reopen")
    public FactResponse reopen(@PathVariable String factId, @RequestBody ReviewRequest body, HttpServletRequest request) {
        Actor actor = guard.require(request, ActorRole.CLINICIAN);
        return FactResponse.of(service.reopen(factId, body.expectedVersion(), body.reason(), actor));
    }

    @PostMapping("/facts/{factId}/correct")
    public FactResponse correct(@PathVariable String factId, @RequestBody CorrectRequest body, HttpServletRequest request) {
        Actor actor = guard.require(request, ActorRole.CLINICIAN);
        return FactResponse.of(service.correct(factId, body.expectedVersion(), body.newValue(), body.reason(), actor));
    }

    private static <E extends Enum<E>> E parse(Class<E> type, String text) {
        if (text == null || text.isBlank()) return null;
        try {
            return Enum.valueOf(type, text.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest("Unknown " + type.getSimpleName() + ": " + text);
        }
    }
}