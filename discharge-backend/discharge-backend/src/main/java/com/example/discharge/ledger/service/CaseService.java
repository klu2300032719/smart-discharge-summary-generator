package com.example.discharge.ledger.service;

import com.example.discharge.ledger.domain.CaseStatus;
import com.example.discharge.ledger.domain.PatientCase;
import com.example.discharge.ledger.repository.PatientCaseRepository;
import com.example.discharge.ledger.security.Actor;
import com.example.discharge.ledger.web.ApiException;
import com.example.discharge.util.LanguageSupport;
import java.time.Instant;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CaseService {

    static final int MIN_IDENTIFIER = 3;
    static final int MAX_IDENTIFIER = 128;

    private final PatientCaseRepository cases;
    private final PseudonymService pseudonyms;

    public CaseService(PatientCaseRepository cases, PseudonymService pseudonyms) {
        this.cases = cases;
        this.pseudonyms = pseudonyms;
    }

    /** @param patientIdentifier real identifier (e.g. an MRN); used only to derive the pseudonym, never stored */
    @Transactional
    public PatientCase create(String patientIdentifier, String language, Actor actor) {
        if (patientIdentifier == null || patientIdentifier.isBlank()
                || patientIdentifier.trim().length() < MIN_IDENTIFIER
                || patientIdentifier.length() > MAX_IDENTIFIER) {
            throw ApiException.badRequest("patientIdentifier must be " + MIN_IDENTIFIER + "-" + MAX_IDENTIFIER + " characters.");
        }
        String lang = null;
        if (language != null && !language.isBlank()) {
            lang = LanguageSupport.find(language)
                    .orElseThrow(() -> ApiException.badRequest("Unsupported language: " + language)).code();
        }
        PatientCase c = new PatientCase();
        c.setId(UUID.randomUUID().toString());
        c.setPseudonymId(pseudonyms.pseudonymize(patientIdentifier));
        c.setLanguage(lang);
        c.setStatus(CaseStatus.OPEN);
        c.setCreatedAt(Instant.now());
        c.setCreatedBy(actor.id());
        return cases.save(c);
    }

    @Transactional(readOnly = true)
    public PatientCase get(String caseId) {
        return cases.findById(caseId).orElseThrow(() -> ApiException.notFound("Case"));
    }

    @Transactional(readOnly = true)
    public Page<PatientCase> list(int page, int size) {
        int safeSize = Math.max(1, Math.min(size, 100));
        return cases.findAll(PageRequest.of(Math.max(0, page), safeSize, Sort.by("createdAt").descending()));
    }
}
