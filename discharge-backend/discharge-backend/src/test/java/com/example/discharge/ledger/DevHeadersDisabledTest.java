package com.example.discharge.ledger;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/** Missing configuration must fail closed (feature unavailable), never insecure. */@SpringBootTest(properties = "app.security.dev-actor-headers=false")
@AutoConfigureMockMvc
class DevHeadersDisabledTest {
    @Autowired MockMvc mvc;

    @Test
    void apiIsDisabledEvenWithValidHeaders() throws Exception {
        mvc.perform(get("/api/v2/cases").header("X-Actor-Id", "t").header("X-Actor-Role", "CLINICIAN"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error").value("AUTH_NOT_CONFIGURED"));
    }
}