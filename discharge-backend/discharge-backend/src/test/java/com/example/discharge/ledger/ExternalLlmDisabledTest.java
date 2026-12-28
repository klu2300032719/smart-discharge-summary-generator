package com.example.discharge.ledger;

import static com.example.discharge.ledger.TestApi.as;
import static com.example.discharge.ledger.TestApi.createCase;
import static com.example.discharge.ledger.TestApi.field;
import static com.example.discharge.ledger.TestApi.upload;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.discharge.ledger.extraction.FactExtractor;
import com.example.discharge.ledger.repository.ClinicalFactRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** Default configuration: external LLM access is OFF, even for synthetic documents. */
@SpringBootTest
@AutoConfigureMockMvc
class ExternalLlmDisabledTest {

    @Autowired MockMvc mvc;
    @Autowired ClinicalFactRepository facts;
    @MockitoBean FactExtractor extractor;

    @Test
    void externalExtractionIsRefusedWhenFlagIsOff() throws Exception {
        when(extractor.isExternal()).thenReturn(true);
        String caseId = createCase(mvc);
        String body = mvc.perform(as(upload(caseId, DocumentApiTest.textPdf("Tab Paracetamol 500 mg twice daily"),
                        "s.pdf", "application/pdf"), "OPERATOR")).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String docId = field(body, "documentId");

        mvc.perform(as(post("/api/v2/cases/" + caseId + "/documents/" + docId + "/extract"), "CLINICIAN"))
                .andExpect(status().isForbidden());
        verify(extractor, never()).extract(anyList());
        assertTrue(facts.findByCaseId(caseId).isEmpty());
    }
}