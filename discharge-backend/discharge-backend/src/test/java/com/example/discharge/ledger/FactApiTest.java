package com.example.discharge.ledger;

import static com.example.discharge.ledger.TestApi.as;
import static com.example.discharge.ledger.TestApi.createCase;
import static com.example.discharge.ledger.TestApi.field;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.discharge.ledger.domain.FactType;
import com.example.discharge.ledger.extraction.ExtractionOutput;
import com.example.discharge.ledger.extraction.FactExtractor;
import com.example.discharge.ledger.extraction.RawFact;
import com.jayway.jsonpath.JsonPath;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** Review workflow, revisions, optimistic locking, role checks and conflicts. Synthetic data only. */
@SpringBootTest(properties = "app.extraction.allow-external-llm=true")
@AutoConfigureMockMvc
class FactApiTest {

    static final String P1 = "Tab Paracetamol 500 mg twice daily";
    static final String P2 = "Tab Paracetamol 650 mg twice daily";

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean FactExtractor extractor;

    String caseId;
    String docId;

    @BeforeEach
    void setUp() throws Exception {
        when(extractor.id()).thenReturn("fake");
        when(extractor.model()).thenReturn("m");
        when(extractor.promptVersion()).thenReturn("p");
        when(extractor.schemaVersion()).thenReturn("s");
        when(extractor.isExternal()).thenReturn(false);
        caseId = createCase(mvc);
        var req = multipart("/api/v2/cases/" + caseId + "/documents")
                .file(new MockMultipartFile("file", "s.pdf", "application/pdf", DocumentApiTest.textPdf(P1, P2)))
                .param("declaredSynthetic", "true");
        docId = field(mvc.perform(as(req, "OPERATOR")).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "documentId");
    }

    // ------------------------------------------------------------------ helpers

    static RawFact raw(FactType t, String group, String value, String evidence, int page) {
        return new RawFact(t, group, value, evidence, page, 0.9);
    }

    void runExtraction(RawFact... facts) throws Exception {
        when(extractor.extract(anyList())).thenReturn(new ExtractionOutput(List.of(facts), "{}"));
        mvc.perform(as(post("/api/v2/cases/" + caseId + "/documents/" + docId + "/extract"), "CLINICIAN"))
                .andExpect(status().isCreated());
    }

    String facts() throws Exception {
        return mvc.perform(as(get("/api/v2/cases/" + caseId + "/facts"), "VIEWER")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    String detail(String factId) throws Exception {
        return mvc.perform(as(get("/api/v2/facts/" + factId), "VIEWER")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    String id(String json, FactType type, String value) {
        List<String> ids = JsonPath.read(json,
                "$[?(@.factType=='" + type + "' && @.currentValue=='" + value + "')].factId");
        assertEquals(1, ids.size(), "expected exactly one " + type + " " + value);
        return ids.get(0);
    }

    long version(String factId) throws Exception {
        return ((Number) JsonPath.read(detail(factId), "$.fact.version")).longValue();
    }

    String statusOf(String factId) throws Exception {
        return JsonPath.read(detail(factId), "$.fact.status");
    }

    org.springframework.test.web.servlet.ResultActions review(String factId, String action, String role,
                                                              Long expectedVersion, String reason) throws Exception {
        String body = "{\"expectedVersion\":" + expectedVersion + ",\"reason\":" + (reason == null ? "null" : "\"" + reason + "\"") + "}";
        return mvc.perform(as(post("/api/v2/facts/" + factId + "/" + action), role)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    String singleDose() throws Exception {
        runExtraction(raw(FactType.MEDICATION_NAME, "g1", "Paracetamol", "Tab Paracetamol 500 mg", 1),
                raw(FactType.DOSE, "g1", "500 mg", "Tab Paracetamol 500 mg", 1));
        return id(facts(), FactType.DOSE, "500 mg");
    }

    // ------------------------------------------------------------------ tests

    @Test
    void clinicianApprovesAndEveryStepIsInTheHashChainedHistory() throws Exception {
        String dose = singleDose();
        assertEquals("UNVERIFIED", statusOf(dose));

        review(dose, "approve", "CLINICIAN", version(dose), "checked against the original document")
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("APPROVED"));

        String d = detail(dose);
        assertEquals(true, JsonPath.read(d, "$.revisionChainValid"));
        assertEquals(List.of("EXTRACTED", "APPROVED"), JsonPath.read(d, "$.revisions[*].action"));
        assertEquals("tester-clinician", JsonPath.read(d, "$.revisions[1].actorId"));
        assertEquals("checked against the original document", JsonPath.read(d, "$.revisions[1].reason"));
    }

    @Test
    void onlyCliniciansMayApproveRejectCorrectOrReopen() throws Exception {
        String dose = singleDose();
        long v = version(dose);
        for (String role : List.of("OPERATOR", "VIEWER")) {
            for (String action : List.of("approve", "reject", "reopen")) {
                review(dose, action, role, v, "because").andExpect(status().isForbidden());
            }
            mvc.perform(as(post("/api/v2/facts/" + dose + "/correct"), role).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"expectedVersion\":" + v + ",\"newValue\":\"250 mg\",\"reason\":\"x\"}"))
                    .andExpect(status().isForbidden());
        }
        mvc.perform(post("/api/v2/facts/" + dose + "/approve").contentType(MediaType.APPLICATION_JSON)
                .content("{\"expectedVersion\":" + v + "}")).andExpect(status().isUnauthorized());
        // a caller cannot claim the internal SYSTEM role, or an unknown role
        review(dose, "approve", "SYSTEM", v, "x").andExpect(status().isUnauthorized());
        review(dose, "approve", "ADMIN", v, "x").andExpect(status().isUnauthorized());

        assertEquals("UNVERIFIED", statusOf(dose));
        assertEquals(v, version(dose));
        assertEquals(1, ((List<?>) JsonPath.read(detail(dose), "$.revisions")).size());
    }

    @Test
    void staleOrMissingVersionIsRejected() throws Exception {
        String dose = singleDose();
        long v = version(dose);
        review(dose, "approve", "CLINICIAN", v, null).andExpect(status().isOk());
        // second reviewer still holds the old version
        review(dose, "reopen", "CLINICIAN", v, "late edit").andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("VERSION_CONFLICT"));
        review(dose, "reopen", "CLINICIAN", null, "no version").andExpect(status().isBadRequest());
        assertEquals("APPROVED", statusOf(dose));
    }

    @Test
    void correctionNeedsReasonKeepsTheOriginalAndReturnsToUnverified() throws Exception {
        String dose = singleDose();
        review(dose, "approve", "CLINICIAN", version(dose), null).andExpect(status().isOk());

        String body = "{\"expectedVersion\":%d,\"newValue\":\"250 mg\",\"reason\":%s}";
        mvc.perform(as(post("/api/v2/facts/" + dose + "/correct"), "CLINICIAN").contentType(MediaType.APPLICATION_JSON)
                        .content(String.format(body, version(dose), "\"\"")))
                .andExpect(status().isBadRequest());

        mvc.perform(as(post("/api/v2/facts/" + dose + "/correct"), "CLINICIAN").contentType(MediaType.APPLICATION_JSON)
                        .content(String.format(body, version(dose), "\"OCR misread the digit\"")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UNVERIFIED"))
                .andExpect(jsonPath("$.currentValue").value("250 mg"))
                .andExpect(jsonPath("$.extractedValue").value("500 mg"))
                .andExpect(jsonPath("$.corrected").value(true))
                .andExpect(jsonPath("$.groundingStatus").value("GROUNDED"));

        String d = detail(dose);
        assertEquals(List.of("EXTRACTED", "APPROVED", "CORRECTED"), JsonPath.read(d, "$.revisions[*].action"));
        assertEquals("500 mg", JsonPath.read(d, "$.revisions[2].oldValue"));
        assertEquals("250 mg", JsonPath.read(d, "$.revisions[2].newValue"));
        assertEquals("APPROVED", JsonPath.read(d, "$.revisions[2].oldStatus"));
        assertEquals("UNVERIFIED", JsonPath.read(d, "$.revisions[2].newStatus"));
        assertEquals(true, JsonPath.read(d, "$.revisionChainValid"));
    }

    @Test
    void rejectNeedsReasonTransitionsAreEnforcedAndReopenWorks() throws Exception {
        String dose = singleDose();
        review(dose, "reject", "CLINICIAN", version(dose), " ").andExpect(status().isBadRequest());
        review(dose, "reject", "CLINICIAN", version(dose), "not on the document").andExpect(status().isOk());
        review(dose, "approve", "CLINICIAN", version(dose), "x").andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("INVALID_TRANSITION"));
        review(dose, "reopen", "CLINICIAN", version(dose), null).andExpect(status().isBadRequest());
        review(dose, "reopen", "CLINICIAN", version(dose), "second opinion").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UNVERIFIED"));
    }

    @Test
    void ungroundedFactNeedsAReasonToBeApproved() throws Exception {
        runExtraction(raw(FactType.MEDICATION_NAME, "g1", "Paracetamol", "Tab Paracetamol 500 mg", 1),
                raw(FactType.DURATION, "g1", "7 days", "for 7 days", 1));
        String dur = id(facts(), FactType.DURATION, "7 days");
        assertEquals("FLAGGED", statusOf(dur));

        review(dur, "approve", "CLINICIAN", version(dur), null).andExpect(status().isBadRequest());
        review(dur, "approve", "CLINICIAN", version(dur), "Confirmed on the paper original")
                .andExpect(status().isOk());
    }

    @Test
    void conflictingDosesAreKeptFlaggedAndNeverResolvedAutomatically() throws Exception {
        runExtraction(
                raw(FactType.MEDICATION_NAME, "g1", "Paracetamol", "Tab Paracetamol 500 mg", 1),
                raw(FactType.DOSE, "g1", "500 mg", "Tab Paracetamol 500 mg", 1),
                raw(FactType.MEDICATION_NAME, "g2", "paracetamol", "Tab Paracetamol 650 mg", 2),
                raw(FactType.DOSE, "g2", "650 mg", "Tab Paracetamol 650 mg", 2));
        String all = facts();
        String d500 = id(all, FactType.DOSE, "500 mg");
        String d650 = id(all, FactType.DOSE, "650 mg");

        for (String id : List.of(d500, d650)) {
            assertEquals("FLAGGED", statusOf(id));
            assertNotNull(JsonPath.read(detail(id), "$.fact.conflictGroupId"));
        }
        assertEquals((Object) JsonPath.read(detail(d500), "$.fact.conflictGroupId"),
                JsonPath.read(detail(d650), "$.fact.conflictGroupId"));
        // both values are preserved, untouched
        assertEquals("500 mg", JsonPath.read(detail(d500), "$.fact.currentValue"));
        assertEquals("650 mg", JsonPath.read(detail(d650), "$.fact.currentValue"));
        // names are not in conflict
        assertEquals("UNVERIFIED", statusOf(id(all, FactType.MEDICATION_NAME, "Paracetamol")));

        review(d500, "approve", "CLINICIAN", version(d500), "looks right").andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("CONFLICT_OPEN"));

        // a human rejects one side; the marker lifts but the survivor still needs its own approval
        review(d650, "reject", "CLINICIAN", version(d650), "page 2 is a different strength").andExpect(status().isOk());
        assertNull(JsonPath.read(detail(d500), "$.fact.conflictGroupId"));
        assertEquals("FLAGGED", statusOf(d500));
        review(d500, "approve", "CLINICIAN", version(d500), "confirmed").andExpect(status().isOk());
    }

    @Test
    void sameValueOnTwoPagesIsNotAConflict() throws Exception {
        runExtraction(
                raw(FactType.MEDICATION_NAME, "g1", "Paracetamol", "Tab Paracetamol 500 mg", 1),
                raw(FactType.FREQUENCY, "g1", "twice daily", "Tab Paracetamol 500 mg twice daily", 1),
                raw(FactType.MEDICATION_NAME, "g2", "Paracetamol", "Tab Paracetamol 650 mg", 2),
                raw(FactType.FREQUENCY, "g2", "Twice  Daily", "Tab Paracetamol 650 mg twice daily", 2));
        String json = facts();
        List<String> markers = JsonPath.read(json, "$[?(@.conflictGroupId != null)].factId");
        assertTrue(markers.isEmpty());
    }

    @Test
    void newConflictingFactPullsAnApprovedFactBackToFlagged() throws Exception {
        String dose = singleDose();
        review(dose, "approve", "CLINICIAN", version(dose), null).andExpect(status().isOk());
        String groupId = JsonPath.read(detail(dose), "$.fact.groupId");

        mvc.perform(as(post("/api/v2/cases/" + caseId + "/facts"), "CLINICIAN").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"documentId\":\"" + docId + "\",\"pageNo\":2,\"factType\":\"DOSE\",\"groupId\":\""
                                + groupId + "\",\"value\":\"650 mg\",\"evidence\":\"Tab Paracetamol 650 mg\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.origin").value("MANUAL"))
                .andExpect(jsonPath("$.status").value("FLAGGED"));

        assertEquals("FLAGGED", statusOf(dose));
        String d = detail(dose);
        assertEquals(List.of("EXTRACTED", "APPROVED", "FLAGGED"), JsonPath.read(d, "$.revisions[*].action"));
        assertEquals("system", JsonPath.read(d, "$.revisions[2].actorId"));
    }

    @Test
    void manualFactsAreGroundedLikeExtractedOnesAndRestrictedToClinicians() throws Exception {
        String body = "{\"documentId\":\"" + docId + "\",\"pageNo\":1,\"factType\":\"ALLERGY\","
                + "\"value\":\"penicillin\",\"evidence\":\"Allergic to penicillin\"}";
        mvc.perform(as(post("/api/v2/cases/" + caseId + "/facts"), "OPERATOR").contentType(MediaType.APPLICATION_JSON)
                .content(body)).andExpect(status().isForbidden());
        mvc.perform(as(post("/api/v2/cases/" + caseId + "/facts"), "CLINICIAN").contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("FLAGGED")) // evidence is not on the page
                .andExpect(jsonPath("$.groundingStatus").value("EVIDENCE_NOT_FOUND"));
    }

    @Test
    void factsCannotBeDeletedAndFiltersWork() throws Exception {
        String dose = singleDose();
        mvc.perform(as(delete("/api/v2/facts/" + dose), "CLINICIAN")).andExpect(status().isMethodNotAllowed());
        assertEquals("UNVERIFIED", statusOf(dose));

        mvc.perform(as(get("/api/v2/cases/" + caseId + "/facts?status=UNVERIFIED&factType=DOSE"), "VIEWER"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
        mvc.perform(as(get("/api/v2/cases/" + caseId + "/facts?status=APPROVED"), "VIEWER"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(as(get("/api/v2/cases/" + caseId + "/facts?status=BOGUS"), "VIEWER"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void tamperingWithHistoryIsDetected() throws Exception {
        String dose = singleDose();
        review(dose, "approve", "CLINICIAN", version(dose), "ok").andExpect(status().isOk());
        assertEquals(true, JsonPath.read(detail(dose), "$.revisionChainValid"));

        jdbc.update("UPDATE fact_revision SET actor_id = 'someone-else' WHERE fact_id = ? AND revision_no = 2", dose);
        assertEquals(false, JsonPath.read(detail(dose), "$.revisionChainValid"));
    }
}