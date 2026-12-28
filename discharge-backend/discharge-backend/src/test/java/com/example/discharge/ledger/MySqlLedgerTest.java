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

import com.example.discharge.ledger.domain.FactType;
import com.example.discharge.ledger.extraction.ExtractionOutput;
import com.example.discharge.ledger.extraction.FactExtractor;
import com.example.discharge.ledger.extraction.RawFact;
import com.jayway.jsonpath.JsonPath;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Runs the real Flyway migration and the fact workflow against the MySQL development database
 * (discharge_research_dev). Skipped unless DB_URL is set in the environment; credentials come only
 * from DB_URL / DB_USERNAME / DB_PASSWORD and are never written anywhere.
 *
 * It adds a few clearly labelled synthetic rows (history is append-only, so they stay).
 * Run:  mvn test -Dtest=MySqlLedgerTest
 */
@EnabledIfEnvironmentVariable(named = "DB_URL", matches = ".+")
@SpringBootTest(properties = {
        "spring.datasource.url=${DB_URL}",
        "spring.datasource.username=${DB_USERNAME}",
        "spring.datasource.password=${DB_PASSWORD}",
        "spring.datasource.driver-class-name=com.mysql.cj.jdbc.Driver",
        "spring.jpa.properties.hibernate.jdbc.time_zone=UTC",
        "spring.flyway.enabled=true"})
@AutoConfigureMockMvc
class MySqlLedgerTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean FactExtractor extractor;

    @Test
    void migrationsAreAppliedToTheDevelopmentDatabaseOnly() {
        assertEquals("discharge_research_dev", jdbc.queryForObject("SELECT DATABASE()", String.class));
        assertEquals(1, jdbc.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history WHERE version = '1' AND success = 1", Integer.class));
        for (String table : List.of("patient_case", "source_document", "document_page", "extraction_run",
                "clinical_fact", "fact_revision", "patient_record")) {
            assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.tables "
                    + "WHERE table_schema = DATABASE() AND table_name = ?", Integer.class, table), table);
        }
    }

    @Test
    void factWorkflowAndHashChainSurviveAMySqlRoundTrip() throws Exception {
        when(extractor.id()).thenReturn("fake");
        when(extractor.model()).thenReturn("m");
        when(extractor.promptVersion()).thenReturn("p");
        when(extractor.schemaVersion()).thenReturn("s");
        when(extractor.isExternal()).thenReturn(false);

        String caseId = createCase(mvc);
        String docId = field(mvc.perform(as(multipart("/api/v2/cases/" + caseId + "/documents")
                        .file(new MockMultipartFile("file", "synthetic-mysql-check.pdf", "application/pdf",
                                DocumentApiTest.textPdf("SYNTHETIC Tab Paracetamol 500 mg twice daily")))
                        .param("declaredSynthetic", "true"), "OPERATOR"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "documentId");

        when(extractor.extract(anyList())).thenReturn(new ExtractionOutput(List.of(
                new RawFact(FactType.MEDICATION_NAME, "g", "Paracetamol", "Tab Paracetamol 500 mg", 1, null),
                new RawFact(FactType.DURATION, "g", "9 days", "for 9 days", 1, null)), "{}"));
        mvc.perform(as(post("/api/v2/cases/" + caseId + "/documents/" + docId + "/extract"), "CLINICIAN"))
                .andExpect(status().isCreated());

        String facts = mvc.perform(as(get("/api/v2/cases/" + caseId + "/facts"), "VIEWER"))
                .andReturn().getResponse().getContentAsString();
        String name = ((List<String>) JsonPath.read(facts, "$[?(@.factType=='MEDICATION_NAME')].factId")).get(0);
        String dur = ((List<String>) JsonPath.read(facts, "$[?(@.factType=='DURATION')].factId")).get(0);
        assertEquals("FLAGGED", JsonPath.read(facts, "$[?(@.factType=='DURATION')].status[0]"));

        long v = ((Number) JsonPath.read(facts, "$[?(@.factType=='MEDICATION_NAME')].version[0]")).longValue();
        mvc.perform(as(post("/api/v2/facts/" + name + "/approve"), "CLINICIAN").contentType(MediaType.APPLICATION_JSON)
                .content("{\"expectedVersion\":" + v + "}")).andExpect(status().isOk());
        // the same (now stale) version again -> optimistic locking
        mvc.perform(as(post("/api/v2/facts/" + name + "/reopen"), "CLINICIAN").contentType(MediaType.APPLICATION_JSON)
                .content("{\"expectedVersion\":" + v + ",\"reason\":\"stale\"}")).andExpect(status().isConflict());
        mvc.perform(as(post("/api/v2/facts/" + name + "/approve"), "OPERATOR").contentType(MediaType.APPLICATION_JSON)
                .content("{\"expectedVersion\":" + (v + 1) + "}")).andExpect(status().isForbidden());

        for (String id : List.of(name, dur)) {
            String d = mvc.perform(as(get("/api/v2/facts/" + id), "VIEWER")).andReturn().getResponse().getContentAsString();
            assertEquals(true, JsonPath.read(d, "$.revisionChainValid"), "hash chain must verify after DB round trip");
        }
    }
}