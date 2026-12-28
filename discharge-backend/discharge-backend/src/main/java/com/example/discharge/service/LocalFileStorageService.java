package com.example.discharge.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.UUID;

/** Default, free storage: copies uploads into a local directory. */
@Service
@ConditionalOnProperty(name = "app.storage.type", havingValue = "local", matchIfMissing = true)
public class LocalFileStorageService implements FileStorage {

    private final Path dir;

    public LocalFileStorageService(@Value("${app.storage.local-dir:./uploads}") String localDir) {
        this.dir = Paths.get(localDir).toAbsolutePath().normalize();
    }

    @Override
    public byte[] read(String uri) {
        try {
            Path p = Paths.get(java.net.URI.create(uri)).toAbsolutePath().normalize();
            if (!p.startsWith(dir)) {
                throw new IllegalArgumentException("Path outside storage directory");
            }
            return Files.readAllBytes(p);
        } catch (IOException e) {
            throw new IllegalStateException("Could not read stored file", e);
        }
    }

    @Override
    public String upload(File file) {
        try {
            Files.createDirectories(dir);
            // random prefix avoids collisions and never uses user-supplied path parts
            Path target = dir.resolve(UUID.randomUUID() + ".bin");
            Files.copy(file.toPath(), target, StandardCopyOption.REPLACE_EXISTING);
            return target.toUri().toString();
        } catch (IOException e) {
            throw new IllegalStateException("Could not store uploaded file", e);
        }
    }
}
