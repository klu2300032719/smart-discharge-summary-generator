package com.example.discharge.controller;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.discharge.exception.ProcessingException;
import com.example.discharge.service.AIService;
import com.example.discharge.service.OCRService;
import java.io.ByteArrayOutputStream;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** Context starts with no AWS and no external services; legacy endpoints still behave. */
@SpringBootTest
@AutoConfigureMockMvc
class DischargeApiIntegrationTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private AIService aiService;

    @MockitoBean
    private OCRService ocrService;

    private static MockMultipartFile png() throws Exception {
        BufferedImage img = new BufferedImage(10, 10, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        return new MockMultipartFile("file", "rx.png", "image/png", out.toByteArray());
    }

    @Test
    void generateStillReturnsSummaryAndCreatesPdfForDownload() throws Exception {
        when(ocrService.extractText(org.mockito.ArgumentMatchers.any())).thenReturn("Tab Paracetamol 500mg BD x 3 days");
        when(aiService.generateSummary(anyString())).thenReturn("Diagnosis: fever");
        when(aiService.extractMedicines(anyString())).thenReturn("1. Paracetamol 500mg BD");

        mvc.perform(multipart("/generate").file(png())
                        .param("patientName", "Test Patient").param("language", "en"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Diagnosis: fever")));

        mvc.perform(get("/download/Test Patient"))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_PDF));
    }

    @Test
    void emptyOcrIsReportedAsErrorNotAsClinicalText() throws Exception {
        when(ocrService.extractText(org.mockito.ArgumentMatchers.any())).thenReturn(null);

        mvc.perform(multipart("/generate").file(png()).param("patientName", "X"))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    void aiFailureIsAnHttpErrorNotAnOrdinaryReply() throws Exception {
        when(ocrService.extractText(org.mockito.ArgumentMatchers.any())).thenReturn("some text");
        when(aiService.generateSummary(anyString()))
                .thenThrow(new ProcessingException(HttpStatus.BAD_GATEWAY, "AI service request failed."));

        mvc.perform(multipart("/generate").file(png()).param("patientName", "X"))
                .andExpect(status().isBadGateway());
    }

    @Test
    void chatEndpointStillExists() throws Exception {
        // no record may exist yet or may exist from other tests; either way the endpoint must answer 200
        when(aiService.chatWithGroq(org.mockito.ArgumentMatchers.any(), anyString())).thenReturn("ok");
        mvc.perform(post("/chat").contentType(MediaType.APPLICATION_JSON).content("{\"question\":\"hi\"}"))
                .andExpect(status().isOk());
    }

    @Test
    void downloadRejectsTraversalAndMissingFiles() throws Exception {
        mvc.perform(get("/download/nonexistent-person")).andExpect(status().isNotFound());
        // encoded traversal never leaves the PDF directory: it is either 404 (sanitised name) or 400/404 from the web layer
        mvc.perform(get("/download/..%2F..%2Fpom")).andExpect(status().is4xxClientError());
    }

    @Test
    void speakWithoutAnyTtsEngineReturnsNoContentSoBrowserVoiceCanTakeOver() throws Exception {
        mvc.perform(get("/api/speak").param("text", "hello").param("lang", "te-IN"))
                .andExpect(status().isNoContent());
    }
}
