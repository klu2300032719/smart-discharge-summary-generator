package com.example.discharge.service;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.core.SdkBytes;
import software.amazon.awssdk.services.textract.TextractClient;
import software.amazon.awssdk.services.textract.model.*;

/** Optional AWS Textract OCR. Only created when app.ocr.cloud=textract. */
@Service
@ConditionalOnProperty(name = "app.ocr.cloud", havingValue = "textract")
public class TextractService implements CloudTextExtractor {

    private TextractClient textract;

    private synchronized TextractClient client() {
        if (textract == null) textract = TextractClient.create();
        return textract;
    }

    @Override
    public String extractText(byte[] bytes) {
        try {
            DetectDocumentTextRequest request = DetectDocumentTextRequest.builder()
                    .document(Document.builder().bytes(SdkBytes.fromByteArray(bytes)).build())
                    .build();

            DetectDocumentTextResponse response = client().detectDocumentText(request);

            StringBuilder result = new StringBuilder();
            for (Block block : response.blocks()) {
                if (block.blockType() == BlockType.LINE) {
                    result.append(block.text()).append("\n");
                }
            }
            return result.toString();
        } catch (Exception e) {
            // Caller falls back to local Tesseract.
            return null;
        }
    }
}
