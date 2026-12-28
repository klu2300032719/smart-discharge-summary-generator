package com.example.discharge.ledger;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;

/** Small helpers shared by the ledger API tests. All data used with them is synthetic. */
final class TestApi {

    private TestApi() {}

    static <B extends AbstractMockHttpServletRequestBuilder<B>> B as(B b, String role) {
        return b.header("X-Actor-Id", "tester-" + role.toLowerCase()).header("X-Actor-Role", role);
    }

    static String field(String json, String name) {
        Matcher m = Pattern.compile("\"" + name + "\":\"([^\"]*)\"").matcher(json);
        if (!m.find()) throw new AssertionError("field " + name + " not in " + json);
        return m.group(1);
    }

    static String createCase(MockMvc mvc) throws Exception {
        String body = mvc.perform(as(post("/api/v2/cases"), "OPERATOR").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"patientIdentifier\":\"SYNTH-" + UUID.randomUUID() + "\",\"language\":\"en\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return field(body, "caseId");
    }

    static MockMultipartHttpServletRequestBuilder upload(String caseId, byte[] bytes, String name, String contentType) {
        return multipart("/api/v2/cases/" + caseId + "/documents")
                .file(new MockMultipartFile("file", name, contentType, bytes))
                .param("declaredSynthetic", "true");
    }
}
