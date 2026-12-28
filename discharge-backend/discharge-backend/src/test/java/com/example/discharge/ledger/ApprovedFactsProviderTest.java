package com.example.discharge.ledger;

import static com.example.discharge.ledger.TestApi.as;
import static com.example.discharge.ledger.TestApi.createCase;
import static com.example.discharge.ledger.TestApi.field;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.discharge.ledger.api.ApprovedFact;
import com.example.discharge.ledger.api.ApprovedFactsProvider;
import com.example.discharge.ledger.domain.FactType;
import com.example.discharge.ledger.extraction.ExtractionOutput;
import com.example.discharge.ledger.extraction.FactExtractor;
import com.example.discharge.ledger.extraction.RawFact;
import com.jayway.jsonpath.JsonPath;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** Only approved, non-conflicting facts may leave the ledger. */
@SpringBootTest
@AutoConfigureMockMvc
class ApprovedFactsProviderTest {

    @Autowired MockMvc mvc;
    @Autowired ApprovedFactsProvider provider;
    @MockitoBean FactExtractor extractor;

    private String facts(String caseId) throws Exception {
        return mvc.perform(as(get("/api/v2/cases/" + caseId + "/facts"), "CLINICIAN")).andReturn().getResponse().getContentAsString();
    }

    private void act(String factId, String action, String body) throws Exception {
        long v = ((Number) JsonPath.read(mvc.perform(as(get("/api/v2/facts/" + factId), "CLINICIAN"))
                .andReturn().getResponse().getContentAsString(), "$.fact.version")).longValue();
        mvc.perform(as(post("/api/v2/facts/" + factId + "/" + action), "CLINICIAN").contentType(MediaType.APPLICATION_JSON)
                .content(body.replace("VER", String.valueOf(v)))).andExpect(status().isOk());
    }

    private String idOf(String json, FactType t, String value) {
        List<String> ids = JsonPath.read(json, "$[?(@.factType=='" + t + "' && @.currentValue=='" + value + "')].factId");
        return ids.get(0);
    }

    @Test
    void onlyApprovedNonConflictingFactsAreReturnedWithTheirCurrentValue() throws Exception {
        when(extractor.id()).thenReturn("fake");
        when(extractor.isExternal()).thenReturn(false);
        String caseId = createCase(mvc);
        String docId = field(mvc.perform(as(multipart("/api/v2/cases/" + caseId + "/documents")
                        .file(new MockMultipartFile("file", "s.pdf", "application/pdf",
                                DocumentApiTest.textPdf("Tab Paracetamol 500 mg twice daily")))
                        .param("declaredSynthetic", "true"), "OPERATOR"))
                .andReturn().getResponse().getContentAsString(), "documentId");
        when(extractor.extract(anyList())).thenReturn(new ExtractionOutput(List.of(
                new RawFact(FactType.MEDICATION_NAME, "g", "Paracetamol", "Tab Paracetamol 500 mg", 1, null),
                new RawFact(FactType.DOSE, "g", "500 mg", "Tab Paracetamol 500 mg", 1, null),
                new RawFact(FactType.FREQUENCY, "g", "twice daily", "Tab Paracetamol 500 mg twice daily", 1, null),
                new RawFact(FactType.DURATION, "g", "7 days", "for 7 days", 1, null),
                new RawFact(FactType.ROUTE, "g", "oral", "Tab Paracetamol 500 mg", 1, null)), "{}"), null);
        mvc.perform(as(post("/api/v2/cases/" + caseId + "/documents/" + docId + "/extract"), "CLINICIAN"))
                .andExpect(status().isCreated());

        assertTrue(provider.approvedFacts(caseId).isEmpty(), "nothing is visible before approval");

        String all = facts(caseId);
        String name = idOf(all, FactType.MEDICATION_NAME, "Paracetamol");
        String dose = idOf(all, FactType.DOSE, "500 mg");
        String freq = idOf(all, FactType.FREQUENCY, "twice daily");
        String dur = idOf(all, FactType.DURATION, "7 days");
        String route = idOf(all, FactType.ROUTE, "oral");

        act(name, "approve", "{\"expectedVersion\":VER}");
        act(dose, "correct", "{\"expectedVersion\":VER,\"newValue\":\"250 mg\",\"reason\":\"misread\"}");
        assertEquals(1, provider.approvedFacts(caseId).size(), "a corrected fact is UNVERIFIED again, so hidden");
        act(dose, "approve", "{\"expectedVersion\":VER}");
        act(freq, "reject", "{\"expectedVersion\":VER,\"reason\":\"wrong\"}");
        // dur (flagged, ungrounded) and route (ungrounded) stay unapproved

        List<ApprovedFact> out = provider.approvedFacts(caseId);
        assertEquals(2, out.size());
        ApprovedFact d = out.stream().filter(f -> f.type() == FactType.DOSE).findFirst().orElseThrow();
        assertEquals("250 mg", d.value());
        assertTrue(d.corrected());
        assertEquals("Tab Paracetamol 500 mg", d.evidenceText());
        assertTrue(out.stream().noneMatch(f -> f.factId().equals(dur) || f.factId().equals(freq) || f.factId().equals(route)));
        assertTrue(provider.approvedFacts("unknown-case").isEmpty());
    }
}