package com.example.discharge.ledger.service;

import com.example.discharge.ledger.api.ApprovedFact;
import com.example.discharge.ledger.api.ApprovedFactsProvider;
import com.example.discharge.ledger.domain.FactStatus;
import com.example.discharge.ledger.repository.ClinicalFactRepository;
import java.util.Comparator;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class LedgerApprovedFactsProvider implements ApprovedFactsProvider {

    private final ClinicalFactRepository facts;

    public LedgerApprovedFactsProvider(ClinicalFactRepository facts) {
        this.facts = facts;
    }

    @Override
    @Transactional(readOnly = true)
    public List<ApprovedFact> approvedFacts(String caseId) {
        return facts.findByCaseIdAndStatus(caseId, FactStatus.APPROVED).stream()
                .filter(f -> f.getConflictGroupId() == null) // defence in depth: conflicts are FLAGGED anyway
                .sorted(Comparator.comparing(f -> f.getCreatedAt()))
                .map(f -> new ApprovedFact(f.getId(), f.getCaseId(), f.getFactType(), f.getGroupId(),
                        f.getCurrentValue(), !f.getExtractedValue().equals(f.getCurrentValue()),
                        f.getDocumentId(), f.getPageNo(), f.getEvidenceText()))
                .toList();
    }
}