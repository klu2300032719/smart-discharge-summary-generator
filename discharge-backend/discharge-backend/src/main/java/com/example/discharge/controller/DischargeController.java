package com.example.discharge.controller;

import com.example.discharge.service.DischargeService;
import com.example.discharge.service.PDFService;
import com.example.discharge.util.FileNames;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

@RestController
@CrossOrigin(origins = "*")
public class DischargeController {

    private static final Logger log = LoggerFactory.getLogger(DischargeController.class);

    @Autowired
    private DischargeService dischargeService;

    @Autowired
    private PDFService pdfService;

    @PostMapping("/generate")
    public ResponseEntity<String> generate(
            @RequestParam String patientName,
            @RequestParam MultipartFile file,
            @RequestParam(defaultValue = "english") String language) throws Exception {

        File temp = File.createTempFile("upload_", ".tmp");
        try {
            file.transferTo(temp);
            // ProcessingException (if any) is turned into a proper HTTP error by GlobalExceptionHandler
            String summary = dischargeService.processFile(patientName, temp, language);
            return ResponseEntity.ok(summary);
        } finally {
            if (!temp.delete()) {
                temp.deleteOnExit();
            }
        }
    }

    @PostMapping("/chat")
    public ResponseEntity<String> chat(@RequestBody Map<String, String> body) {
        String question = body.get("question");
        return ResponseEntity.ok(dischargeService.chat(question));
    }

    @GetMapping("/download/{patientName}")
    public ResponseEntity<Resource> download(@PathVariable String patientName) {
        try {
            Path path = FileNames.resolvePdf(pdfService.getPdfDir(), patientName);
            if (Files.isRegularFile(path) && Files.isReadable(path)) {
                Resource resource = new FileSystemResource(path);
                return ResponseEntity.ok()
                        .contentType(MediaType.APPLICATION_PDF)
                        .header(HttpHeaders.CONTENT_DISPOSITION,
                                "attachment; filename=\"" + path.getFileName() + "\"")
                        .body(resource);
            }
            return ResponseEntity.notFound().build();
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().build();
        } catch (Exception e) {
            log.error("Download failed", e);
            return ResponseEntity.internalServerError().build();
        }
    }
}
