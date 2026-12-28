package com.example.discharge.ledger.web;

import com.example.discharge.ledger.domain.ActorRole;
import com.example.discharge.ledger.domain.PatientCase;
import com.example.discharge.ledger.security.Actor;
import com.example.discharge.ledger.security.ActorGuard;
import com.example.discharge.ledger.service.CaseService;
import com.example.discharge.ledger.web.dto.CaseDtos.CasePage;
import com.example.discharge.ledger.web.dto.CaseDtos.CaseResponse;
import com.example.discharge.ledger.web.dto.CaseDtos.CreateCaseRequest;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v2/cases")
public class CaseController {

    private final CaseService caseService;
    private final ActorGuard guard;

    public CaseController(CaseService caseService, ActorGuard guard) {
        this.caseService = caseService;
        this.guard = guard;
    }

    @PostMapping
    public ResponseEntity<CaseResponse> create(@RequestBody CreateCaseRequest body, HttpServletRequest request) {
        Actor actor = guard.require(request, ActorRole.CLINICIAN, ActorRole.OPERATOR);
        PatientCase c = caseService.create(body.patientIdentifier(), body.language(), actor);
        return ResponseEntity.status(HttpStatus.CREATED).body(CaseResponse.of(c));
    }

    @GetMapping("/{caseId}")
    public CaseResponse get(@PathVariable String caseId, HttpServletRequest request) {
        guard.require(request, ActorRole.CLINICIAN, ActorRole.OPERATOR, ActorRole.VIEWER);
        return CaseResponse.of(caseService.get(caseId));
    }

    @GetMapping
    public CasePage list(@RequestParam(defaultValue = "0") int page,
                         @RequestParam(defaultValue = "20") int size,
                         HttpServletRequest request) {
        guard.require(request, ActorRole.CLINICIAN, ActorRole.OPERATOR, ActorRole.VIEWER);
        Page<PatientCase> p = caseService.list(page, size);
        return new CasePage(p.getContent().stream().map(CaseResponse::of).toList(),
                p.getNumber(), p.getSize(), p.getTotalElements(), p.getTotalPages());
    }
}
