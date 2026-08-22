package com.example.ryokai.integration.storage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.UUID;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

/**
 * Development fallback: writes files to a local directory. Never used in
 * production (stateless platforms can't persist the filesystem).
 */
@Service
@ConditionalOnProperty(name = "app.storage.provider", havingValue = "local", matchIfMissing = true)
public class LocalFileStorageService implements FileStorageService {

    private final FileStorageProperties props;

    public LocalFileStorageService(FileStorageProperties props) {
        this.props = props;
    }

    @Override
    public StoredFile store(String folder, MultipartFile file) {
        String key = folder + "/" + UUID.randomUUID() + "-" + sanitize(file.getOriginalFilename());
        Path target = resolveWithinRoot(key);
        try {
            Files.createDirectories(target.getParent());
            try (var in = file.getInputStream()) {
                Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            throw new IllegalStateException("Failed to store file locally", e);
        }
        return new StoredFile(key, key, file.getOriginalFilename(), file.getSize());
    }

    @Override
    public LoadedFile load(String key) {
        Path target = resolveWithinRoot(key);
        if (!Files.exists(target)) {
            throw new IllegalArgumentException("Stored file not found: " + key);
        }
        try {
            String contentType = Files.probeContentType(target);
            return new LoadedFile(
                    key,
                    target.getFileName().toString(),
                    contentType != null ? contentType : "application/octet-stream",
                    Files.readAllBytes(target));
        } catch (IOException e) {
            throw new IllegalStateException("Failed to read stored file: " + key, e);
        }
    }

    /**
     * Resolves the key inside the local root and rejects any path that tries to
     * escape it (defence against ../ traversal in stored keys).
     */
    private Path resolveWithinRoot(String key) {
        if (key == null || key.isBlank()) {
            throw new IllegalArgumentException("Storage key must not be blank");
        }
        Path root = Paths.get(props.getLocalDir()).toAbsolutePath().normalize();
        Path target = root.resolve(key).toAbsolutePath().normalize();
        if (!target.startsWith(root)) {
            throw new IllegalArgumentException("Invalid storage key: " + key);
        }
        return target;
    }

    private String sanitize(String name) {
        if (name == null || name.isBlank()) {
            return "file";
        }
        return name.replaceAll("[^a-zA-Z0-9._-]", "_");
    }
}
