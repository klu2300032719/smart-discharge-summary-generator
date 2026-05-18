package com.example.discharge.service;

import org.springframework.stereotype.Service;
import software.amazon.awssdk.core.SdkBytes;
import software.amazon.awssdk.services.textract.TextractClient;
import software.amazon.awssdk.services.textract.model.*;

@Service
public class TextractService {

    private final TextractClient textract = TextractClient.create();

    public String extractText(byte[] bytes) {

        DetectDocumentTextRequest request = DetectDocumentTextRequest.builder()
                .document(Document.builder()
                        .bytes(SdkBytes.fromByteArray(bytes))
                        .build())
                .build();

        DetectDocumentTextResponse response = textract.detectDocumentText(request);

        StringBuilder result = new StringBuilder();

        for (Block block : response.blocks()) {
            if (block.blockType() == BlockType.LINE) {
                result.append(block.text()).append("\n");
            }
        }

        return result.toString();
    }
}