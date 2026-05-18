package com.example.discharge.service;

import org.springframework.stereotype.Service;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;

import java.io.File;

@Service
public class S3Service {

    private final S3Client s3 = S3Client.create();
    private final String bucket = "discharge-files-varshini"; // change

    public String upload(File file) {
        s3.putObject(
            PutObjectRequest.builder()
                .bucket(bucket)
                .key(file.getName())
                .build(),
            file.toPath()
        );
        return "https://" + bucket + ".s3.amazonaws.com/" + file.getName();
    }
}