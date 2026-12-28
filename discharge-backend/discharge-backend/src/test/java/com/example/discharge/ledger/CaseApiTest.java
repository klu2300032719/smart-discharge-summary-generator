package com.example.discharge.ledger;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest
@AutoConfigureMockMvc
class CaseApiTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    static MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder b, String role) {
        return b.header("X-Actor-Id", "tester-1").header("X-Actor-Role", role);
    }

    static String json(String identifier, String language) {
        return "{\"patientIdentifier\":" + (identifier == null ? "null" : "\"" + identifier + "\"")
                + ",\"language\":" + (language == null ? "null" : "\"" + language + "\"") + "}";
    }

    String createCase(String identifier) throws Exception {
        String body = mvc.perform(as(post("/api/v2/cases"), "OPERATOR")
                        .contentType(MediaType.APPLICATION_JSON).content(json(identifier, "te")))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return body;
    }

    @Test
    void createsCaseWithPseudonymAndNeverReturnsOrStoresTheIdentifier() throws Exception {
        String id = "SYNTH-MRN-0001-Zxq";
        String body = createCase(id);

        assertFalse(body.contains(id));
        assertTrue(body.matches(".*\"pseudonymId\":\"[0-9a-f]{64}\".*"), body);
        assertTrue(body.contains("\"language\":\"te\""));
        assertTrue(body.contains("\"status\":\"OPEN\""));
        assertTrue(body.contains("\"createdBy\":\"tester-1\""));

        List<Map<String, Object>> rows = jdbc.queryForList("SELECT * FROM patient_case");
        for (Map<String, Object> row : rows) {
            for (Object v : row.values()) {
                assertFalse(String.valueOf(v).toLowerCase().contains("synth-mrn-0001-zxq"));
            }
        }
    }

    @Test
    void pseudonymIsDeterministicAndNormalisedButDiffersBetweenPatients() throws Exception {
        String a1 = createCase("SYNTH-AAA-1");
        String a2 = createCase("  synth-aaa-1  ");
        String b = createCase("SYNTH-BBB-2");
        assertEquals(extract(a1, "pseudonymId"), extract(a2, "pseudonymId"));
        assertNotEquals(extract(a1, "pseudonymId"), extract(b, "pseudonymId"));
        assertNotEquals(extract(a1, "caseId"), extract(a2, "caseId")); // separate episodes
    }

    static String extract(String json, String field) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\"" + field + "\":\"([^\"]+)\"").matcher(json);
        assertTrue(m.find(), json);
        return m.group(1);
    }

    @Test
    void getAndListWork() throws Exception {
        String caseId = extract(createCase("SYNTH-LIST-1"), "caseId");
        mvc.perform(as(get("/api/v2/cases/" + caseId), "VIEWER"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.caseId").value(caseId));
        mvc.perform(as(get("/api/v2/cases?page=0&size=5"), "VIEWER"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items").isArray());
        mvc.perform(as(get("/api/v2/cases/does-not-exist"), "VIEWER")).andExpect(status().isNotFound());
    }

    @Test
    void missingOrInvalidActorHeadersAreRejected() throws Exception {
        mvc.perform(post("/api/v2/cases").contentType(MediaType.APPLICATION_JSON).content(json("SYNTH-X-1", null)))
                .andExpect(status().isUnauthorized());
        mvc.perform(as(post("/api/v2/cases"), "WIZARD").contentType(MediaType.APPLICATION_JSON).content(json("SYNTH-X-1", null)))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v2/cases").header("X-Actor-Id", "bad id!").header("X-Actor-Role", "OPERATOR")
                        .contentType(MediaType.APPLICATION_JSON).content(json("SYNTH-X-1", null)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void systemRoleCannotBeClaimedByCallers() throws Exception {
        mvc.perform(as(post("/api/v2/cases"), "SYSTEM").contentType(MediaType.APPLICATION_JSON).content(json("SYNTH-X-1", null)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void viewerCannotCreateCases() throws Exception {
        mvc.perform(as(post("/api/v2/cases"), "VIEWER").contentType(MediaType.APPLICATION_JSON).content(json("SYNTH-X-1", null)))
                .andExpect(status().isForbidden());
    }

    @Test
    void nonLoopbackCallersAreRejected() throws Exception {
        mvc.perform(as(get("/api/v2/cases"), "CLINICIAN").with(r -> {
            r.setRemoteAddr("10.20.30.40");
            return r;
        })).andExpect(status().isForbidden()).andExpect(jsonPath("$.error").value("LOCAL_ONLY"));
    }

    @Test
    void validatesInput() throws Exception {
        mvc.perform(as(post("/api/v2/cases"), "OPERATOR").contentType(MediaType.APPLICATION_JSON).content(json("ab", null)))
                .andExpect(status().isBadRequest());
        mvc.perform(as(post("/api/v2/cases"), "OPERATOR").contentType(MediaType.APPLICATION_JSON).content(json(null, null)))
                .andExpect(status().isBadRequest());
        mvc.perform(as(post("/api/v2/cases"), "OPERATOR").contentType(MediaType.APPLICATION_JSON).content(json("SYNTH-OK-1", "klingon")))
                .andExpect(status().isBadRequest());
        mvc.perform(as(post("/api/v2/cases"), "OPERATOR").contentType(MediaType.APPLICATION_JSON).content("not json"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void allEightLanguagesAreAcceptedForACase() throws Exception {
        for (String lang : new String[]{"en", "te", "hi", "ta", "kn", "ml", "pa", "ur"}) {
            mvc.perform(as(post("/api/v2/cases"), "OPERATOR").contentType(MediaType.APPLICATION_JSON)
                            .content(json("SYNTH-LANG-" + lang, lang)))
                    .andExpect(status().isCreated()).andExpect(jsonPath("$.language").value(lang));
        }
    }
}
