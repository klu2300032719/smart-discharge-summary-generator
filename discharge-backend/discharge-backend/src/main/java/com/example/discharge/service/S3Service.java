package com.example.discharge.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;

import java.io.File;
import java.util.UUID;

/**
 * Optional AWS S3 storage. Only created when app.storage.type=s3.
 * Credentials come from the standard AWS provider chain (never from code).
 */
@Service
@ConditionalOnProperty(name = "app.storage.type", havingValue = "s3")
public class S3Service implements FileStorage {

    private final String bucket;
    private S3Client s3;

    public S3Service(@Value("${app.storage.s3-bucket:}") String bucket) {
        if (bucket == null || bucket.isBlank()) {
            throw new IllegalStateException("app.storage.s3-bucket (S3_BUCKET) must be set when STORAGE_TYPE=s3");
        }
        this.bucket = bucket;
    }

    private synchronized S3Client client() {
        if (s3 == null) s3 = S3Client.create();
        return s3;
    }

    @Override
    public String upload(File file) {
        String key = UUID.randomUUID() + "-" + file.getName();
        client().putObject(
                PutObjectRequest.builder().bucket(bucket).key(key).build(),
                file.toPath());
        return "https://" + bucket + ".s3.amazonaws.com/" + key;
    }
}
