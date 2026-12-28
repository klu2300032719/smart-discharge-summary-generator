package com.example.discharge.ledger;

import static org.junit.jupiter.api.Assertions.*;

import com.example.discharge.ledger.domain.*;
import com.example.discharge.ledger.repository.*;
import com.example.discharge.model.PatientRecord;
import com.example.discharge.repository.PatientRepository;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

/** Verifies the Flyway-created schema, the entity mappings and the immutability / locking rules (step 1a). */
@SpringBootTest
class LedgerSchemaIntegrationTest {

    @Autowired PatientCaseRepository cases;
    @Autowired SourceDocumentRepository docs;
    @Autowired ClinicalFactRepository facts;
    @Autowired FactRevisionRepository revisions;
    @Autowired PatientRepository legacyRepo;
    @Autowired JdbcTemplate jdbc;

    static String id() { return UUID.randomUUID().toString(); }

    PatientCase newCase() {
        PatientCase c = new PatientCase();
        c.setId(id());
        c.setPseudonymId("a".repeat(64));
        c.setLanguage("en");
        c.setStatus(CaseStatus.OPEN);
        c.setCreatedAt(Instant.now());
        c.setCreatedBy("test");
        return cases.save(c);
    }

    SourceDocument newDoc(String caseId, String sha) {
        SourceDocument d = new SourceDocument();
        d.setId(id());
        d.setCaseId(caseId);
        d.setOriginalFileName("synthetic_rx.png");
        d.setMediaType("image/png");
        d.setSha256(sha);
        d.setSizeBytes(10);
        d.setStorageUri("file:///x");
        d.setDocumentType(DocumentType.PRESCRIPTION);
        d.setOcrStatus(OcrStatus.PENDING);
        d.setDeclaredSynthetic(true);
        d.setRegisteredAt(Instant.now());
        d.setRegisteredBy("test");
        return docs.save(d);
    }

    ClinicalFact newFact(String caseId, String docId) {
        ClinicalFact f = new ClinicalFact();
        f.setId(id());
        f.setCaseId(caseId);
        f.setFactType(FactType.DOSE);
        f.setOrigin(FactOrigin.EXTRACTED);
        f.setExtractedValue("500 mg");
        f.setCurrentValue("500 mg");
        f.setDocumentId(docId);
        f.setPageNo(1);
        f.setEvidenceText("Tab X 500 mg");
        f.setGroundingStatus(GroundingStatus.GROUNDED);
        f.setStatus(FactStatus.UNVERIFIED);
        f.setCreatedAt(Instant.now());
        f.setCreatedBy("test");
        f.setUpdatedAt(Instant.now());
        return facts.saveAndFlush(f);
    }

    @Test
    void flywayCreatedAllLedgerTablesAndKeptLegacyTable() {
        for (String t : new String[]{"patient_case", "source_document", "document_page", "extraction_run",
                "clinical_fact", "fact_revision", "patient_record"}) {
            Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM " + t, Integer.class);
            assertNotNull(n, t);
        }
        Integer applied = jdbc.queryForObject("SELECT COUNT(*) FROM flyway_schema_history WHERE success = TRUE", Integer.class);
        assertTrue(applied >= 1);
    }

    @Test
    void legacyPatientRecordStillWorks() {
        PatientRecord r = new PatientRecord();
        r.setPatientName("Legacy Synthetic");
        r.setRawText("raw");
        r.setGeneratedSummary("summary");
        r.setMedicines("meds");
        r.setLanguage("en");
        PatientRecord saved = legacyRepo.save(r);
        assertNotNull(saved.getId());
        assertEquals("Legacy Synthetic", legacyRepo.findTopByOrderByIdDesc().getPatientName());
    }

    @Test
    void extractedValueAndProvenanceAreImmutableCurrentValueIsNot() {
        PatientCase c = newCase();
        SourceDocument d = newDoc(c.getId(), "1".repeat(64));
        ClinicalFact f = newFact(c.getId(), d.getId());

        f.setExtractedValue("TAMPERED");
        f.setEvidenceText("TAMPERED");
        f.setCurrentValue("250 mg");
        facts.saveAndFlush(f);

        ClinicalFact reloaded = facts.findById(f.getId()).orElseThrow();
        assertEquals("500 mg", reloaded.getExtractedValue());
        assertEquals("Tab X 500 mg", reloaded.getEvidenceText());
        assertEquals("250 mg", reloaded.getCurrentValue());
    }

    @Test
    void optimisticLockingRejectsStaleWrites() {
        PatientCase c = newCase();
        SourceDocument d = newDoc(c.getId(), "2".repeat(64));
        ClinicalFact f = newFact(c.getId(), d.getId());

        ClinicalFact a = facts.findById(f.getId()).orElseThrow();
        ClinicalFact b = facts.findById(f.getId()).orElseThrow();
        a.setStatus(FactStatus.FLAGGED);
        facts.saveAndFlush(a);
        b.setStatus(FactStatus.APPROVED);
        assertThrows(org.springframework.orm.ObjectOptimisticLockingFailureException.class, () -> facts.saveAndFlush(b));
    }

    @Test
    void duplicateDocumentHashInSameCaseIsRejectedByTheDatabase() {
        PatientCase c = newCase();
        newDoc(c.getId(), "3".repeat(64));
        assertThrows(DataIntegrityViolationException.class, () -> newDoc(c.getId(), "3".repeat(64)));
    }

    @Test
    void foreignKeysAreEnforced() {
        assertThrows(DataIntegrityViolationException.class, () -> newDoc("00000000-0000-0000-0000-000000000000", "4".repeat(64)));
    }

    @Test
    void revisionNumbersAreUniquePerFactAndRowsAreImmutable() {
        PatientCase c = newCase();
        SourceDocument d = newDoc(c.getId(), "5".repeat(64));
        ClinicalFact f = newFact(c.getId(), d.getId());

        FactRevision r = rev(f.getId(), 1);
        revisions.saveAndFlush(r);
        assertThrows(DataIntegrityViolationException.class, () -> revisions.saveAndFlush(rev(f.getId(), 1)));

        FactRevision loaded = revisions.findById(r.getId()).orElseThrow();
        loaded.setReason("TAMPERED");
        revisions.saveAndFlush(loaded);
        assertNull(revisions.findById(r.getId()).orElseThrow().getReason());
    }

    private FactRevision rev(String factId, int no) {
        FactRevision r = new FactRevision();
        r.setId(id());
        r.setFactId(factId);
        r.setRevisionNo(no);
        r.setAction(RevisionAction.EXTRACTED);
        r.setNewValue("500 mg");
        r.setNewStatus(FactStatus.UNVERIFIED);
        r.setActorId("test");
        r.setActorRole(ActorRole.SYSTEM);
        r.setCreatedAt(Instant.now());
        r.setHash("f".repeat(64));
        return r;
    }
}
