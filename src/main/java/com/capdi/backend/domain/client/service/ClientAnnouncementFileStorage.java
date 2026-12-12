package com.capdi.backend.domain.client.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.UUID;

@Component
public class ClientAnnouncementFileStorage {
    private final Path directory;
    public ClientAnnouncementFileStorage(@Value("${file.storage.upload-dir}") String root) {
        directory = Path.of(root).toAbsolutePath().normalize().resolve("client-announcements").normalize();
    }
    public Path write(MultipartFile file) throws IOException {
        Files.createDirectories(directory);
        Path path = directory.resolve(UUID.randomUUID().toString()).normalize();
        if (!path.getParent().equals(directory)) throw new IOException("Invalid storage path");
        try (var input = file.getInputStream()) { Files.copy(input, path); }
        return path;
    }
    public void delete(Path path) {
        try {
            Path normalized = path.toAbsolutePath().normalize();
            if (normalized.getParent().equals(directory)) Files.deleteIfExists(normalized);
        } catch (IOException ignored) { /* Reconciled by operational storage cleanup. */ }
    }
    public Path resolveStoredPath(String value) {
        Path path = Path.of(value).toAbsolutePath().normalize();
        if (!path.getParent().equals(directory)) throw new IllegalArgumentException("Invalid stored path");
        return path;
    }
}
