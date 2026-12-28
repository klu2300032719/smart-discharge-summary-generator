package com.example.discharge.ledger;

import static com.example.discharge.ledger.TestApi.as;
import static com.example.discharge.ledger.TestApi.createCase;
import static com.example.discharge.ledger.TestApi.field;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.discharge.ledger.domain.ClinicalFact;
import com.example.discharge.ledger.domain.FactRevision;
import com.example.discharge.ledger.domain.FactStatus;
import com.example.discharge.ledger.domain.FactType;
import com.example.discharge.ledger.domain.GroundingStatus;
import com.example.discharge.ledger.domain.RevisionAction;
import com.example.discharge.ledger.extraction.ExtractionException;
import com.example.discharge.ledger.extraction.ExtractionOutput;
import com.example.discharge.ledger.extraction.FactExtractor;
import com.example.discharge.ledger.extraction.RawFact;
import com.example.discharge.ledger.repository.ClinicalFactRepository;
import com.example.discharge.ledger.repository.FactRevisionRepository;
import com.example.discharge.ledger.service.RevisionRecorder;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** Extraction -> grounding -> ledger, with a fake extractor and synthetic documents. */
@SpringBootTest(properties = "app.extraction.allow-external-llm=true")
@AutoConfigureMockMvc
class ExtractionApiTest {

    static final String PAGE_TEXT = "Tab Paracetamol 500 mg twice daily";

    @Autowired MockMvc mvc;
    @Autowired ClinicalFactRepository facts;
    @Autowired FactRevisionRepository revisions;
    @MockitoBean FactExtractor extractor;

    @BeforeEach
    void setUp() {
        when(extractor.id()).thenReturn("fake");
        when(extractor.model()).thenReturn("fake-model-1");
        when(extractor.promptVersion()).thenReturn("p1");
        when(extractor.schemaVersion()).thenReturn("s1");
        when(extractor.isExternal()).thenReturn(true);
    }

    private String documentWithText(String caseId, boolean synthetic) throws Exception {
        var req = multipart("/api/v2/cases/" + caseId + "/documents")
                .file(new MockMultipartFile("file", "synthetic.pdf", "application/pdf", DocumentApiTest.textPdf(PAGE_TEXT)))
                .param("declaredSynthetic", String.valueOf(synthetic));
        String body = mvc.perform(as(req, "OPERATOR")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.ocrStatus").value("COMPLETED")).andReturn().getResponse().getContentAsString();
        return field(body, "documentId");
    }

    private String extract(String caseId, String docId, String role) throws Exception {
        return mvc.perform(as(post("/api/v2/cases/" + caseId + "/documents/" + docId + "/extract"), role))
                .andReturn().getResponse().getContentAsString();
    }

    private static RawFact raw(FactType t, String group, String value, String evidence) {
        return new RawFact(t, group, value, evidence, 1, 0.99);
    }

    @Test
    void groundedFactsAreUnverifiedAndUngroundedOnesAreFlaggedNeverDropped() throws Exception {
        when(extractor.extract(anyList())).thenReturn(new ExtractionOutput(List.of(
                raw(FactType.MEDICATION_NAME, "g1", "Paracetamol", "Tab Paracetamol 500 mg"),
                raw(FactType.DOSE, "g1", "500 mg", "Tab Paracetamol 500 mg"),
                raw(FactType.DURATION, "g1", "7 days", "for 7 days"),                    // invented
                raw(FactType.FREQUENCY, "g1", "thrice daily", "Tab Paracetamol 500 mg")  // evidence does not support
        ), "{\"raw\":true}"));

        String caseId = createCase(mvc);
        String docId = documentWithText(caseId, true);

        mvc.perform(as(post("/api/v2/cases/" + caseId + "/documents/" + docId + "/extract"), "CLINICIAN"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.factsCreated").value(4))
                .andExpect(jsonPath("$.factsFlagged").value(2))
                .andExpect(jsonPath("$.extractor").value("fake"))
                .andExpect(jsonPath("$.model").value("fake-model-1"))
                .andExpect(jsonPath("$.promptVersion").value("p1"))
                .andExpect(jsonPath("$.schemaVersion").value("s1"))
                .andExpect(jsonPath("$.rawResponse").doesNotExist());

        List<ClinicalFact> all = facts.findByCaseId(caseId);
        assertEquals(4, all.size());
        assertTrue(all.stream().noneMatch(f -> f.getStatus() == FactStatus.APPROVED), "nothing is ever auto-approved");
        assertEquals(1, all.stream().map(ClinicalFact::getGroupId).distinct().count());

        ClinicalFact dose = byType(all, FactType.DOSE);
        assertEquals(FactStatus.UNVERIFIED, dose.getStatus());
        assertEquals(GroundingStatus.GROUNDED, dose.getGroundingStatus());
        assertEquals(1, dose.getPageNo());
        assertEquals("Tab Paracetamol 500 mg",
                PAGE_TEXT.substring(dose.getEvidenceStart(), dose.getEvidenceEnd()));
        assertEquals("500 mg", dose.getExtractedValue());
        assertEquals(0.99, dose.getExtractorConfidence());

        ClinicalFact invented = byType(all, FactType.DURATION);
        assertEquals(FactStatus.FLAGGED, invented.getStatus());
        assertEquals(GroundingStatus.EVIDENCE_NOT_FOUND, invented.getGroundingStatus());
        assertEquals("7 days", invented.getExtractedValue()); // original is preserved, not corrected

        ClinicalFact unsupported = byType(all, FactType.FREQUENCY);
        assertEquals(FactStatus.FLAGGED, unsupported.getStatus());
        assertEquals(GroundingStatus.VALUE_NOT_IN_EVIDENCE, unsupported.getGroundingStatus());

        // revision log: EXTRACTED for all, plus a SYSTEM FLAGGED entry for the ungrounded ones
        List<FactRevision> good = revisions.findByFactIdOrderByRevisionNoAsc(dose.getId());
        assertEquals(1, good.size());
        assertEquals(RevisionAction.EXTRACTED, good.get(0).getAction());
        assertEquals(FactStatus.UNVERIFIED, good.get(0).getNewStatus());

        List<FactRevision> bad = revisions.findByFactIdOrderByRevisionNoAsc(invented.getId());
        assertEquals(2, bad.size());
        assertEquals(RevisionAction.FLAGGED, bad.get(1).getAction());
        assertEquals("system", bad.get(1).getActorId());
        assertEquals(bad.get(0).getHash(), bad.get(1).getPrevHash());
        for (FactRevision r : bad) assertEquals(RevisionRecorder.computeHash(r), r.getHash());
    }

    private static ClinicalFact byType(List<ClinicalFact> all, FactType t) {
        return all.stream().filter(f -> f.getFactType() == t).findFirst().orElseThrow();
    }

    @Test
    void missingInformationStaysMissing() throws Exception {
        when(extractor.extract(anyList())).thenReturn(new ExtractionOutput(List.of(
                raw(FactType.MEDICATION_NAME, "g1", "Paracetamol", "Tab Paracetamol 500 mg")), "{}"));
        String caseId = createCase(mvc);
        String docId = documentWithText(caseId, true);
        extract(caseId, docId, "OPERATOR");

        List<ClinicalFact> all = facts.findByCaseId(caseId);
        assertEquals(1, all.size());
        assertTrue(all.stream().noneMatch(f -> f.getFactType() == FactType.ALLERGY), "no allergy fact is invented");
    }

    @Test
    void extractorFailureIsRecordedAndSavesNoFacts() throws Exception {
        when(extractor.extract(anyList())).thenThrow(new ExtractionException("model answer invalid", "[raw]"));
        String caseId = createCase(mvc);
        String docId = documentWithText(caseId, true);

        mvc.perform(as(post("/api/v2/cases/" + caseId + "/documents/" + docId + "/extract"), "CLINICIAN"))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.errorMessage").value("model answer invalid"));
        assertTrue(facts.findByCaseId(caseId).isEmpty());

        mvc.perform(as(get("/api/v2/cases/" + caseId + "/extraction-runs"), "VIEWER"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].status").value("FAILED"));
    }

    @Test
    void unexpectedExtractorErrorDoesNotLeakDetails() throws Exception {
        when(extractor.extract(anyList())).thenThrow(new IllegalStateException("secret-detail"));
        String caseId = createCase(mvc);
        String docId = documentWithText(caseId, true);
        String body = extract(caseId, docId, "CLINICIAN");
        assertTrue(body.contains("FAILED"));
        assertFalse(body.contains("secret-detail"));
    }

    @Test
    void documentNotDeclaredSyntheticIsNeverSentToAnExternalExtractor() throws Exception {
        String caseId = createCase(mvc);
        String docId = documentWithText(caseId, false);
        mvc.perform(as(post("/api/v2/cases/" + caseId + "/documents/" + docId + "/extract"), "CLINICIAN"))
                .andExpect(status().isForbidden());
        verify(extractor, never()).extract(anyList());
        assertTrue(facts.findByCaseId(caseId).isEmpty());
    }

    @Test
    void localExtractorDoesNotNeedSyntheticDeclaration() throws Exception {
        when(extractor.isExternal()).thenReturn(false);
        when(extractor.extract(anyList())).thenReturn(new ExtractionOutput(List.of(), "{}"));
        String caseId = createCase(mvc);
        String docId = documentWithText(caseId, false);
        mvc.perform(as(post("/api/v2/cases/" + caseId + "/documents/" + docId + "/extract"), "CLINICIAN"))
                .andExpect(status().isCreated());
    }

    @Test
    void rolesAreEnforcedAndSecondExtractionIsRefused() throws Exception {
        when(extractor.extract(anyList())).thenReturn(new ExtractionOutput(List.of(), "{}"));
        String caseId = createCase(mvc);
        String docId = documentWithText(caseId, true);
        String url = "/api/v2/cases/" + caseId + "/documents/" + docId + "/extract";

        mvc.perform(as(post(url), "VIEWER")).andExpect(status().isForbidden());
        mvc.perform(post(url)).andExpect(status().isUnauthorized());
        verify(extractor, never()).extract(anyList());

        mvc.perform(as(post(url), "OPERATOR")).andExpect(status().isCreated());
        mvc.perform(as(post(url), "CLINICIAN")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("ALREADY_EXTRACTED"));
    }

    @Test
    void documentOfAnotherCaseIsNotFound() throws Exception {
        String caseA = createCase(mvc);
        String caseB = createCase(mvc);
        String docId = documentWithText(caseA, true);
        mvc.perform(as(post("/api/v2/cases/" + caseB + "/documents/" + docId + "/extract"), "CLINICIAN"))
                .andExpect(status().isNotFound());
    }

    @Test
    void contentTypeIsNotRequiredForExtract() throws Exception {
        when(extractor.extract(anyList())).thenReturn(new ExtractionOutput(List.of(), "{}"));
        String caseId = createCase(mvc);
        String docId = documentWithText(caseId, true);
        mvc.perform(as(post("/api/v2/cases/" + caseId + "/documents/" + docId + "/extract"), "CLINICIAN")
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isCreated());
    }
}