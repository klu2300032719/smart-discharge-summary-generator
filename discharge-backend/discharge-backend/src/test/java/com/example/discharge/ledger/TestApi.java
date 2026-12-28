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

    /**
     * Value of the single match of a JsonPath filter expression such as {@code $[?(@.type=='X')].status}.
     * Filter expressions always yield a list, so appending [0] to them (.status[0]) silently returns an
     * empty list instead of the first element; this helper reads the list and fails loudly on 0 or 2+ matches.
     */
    @SuppressWarnings("unchecked")
    static <T> T only(String json, String filterPath) {
        java.util.List<T> matches = com.jayway.jsonpath.JsonPath.read(json, filterPath);
        if (matches.size() != 1) throw new AssertionError("expected exactly one match for " + filterPath + " but got " + matches.size());
        return matches.get(0);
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
