package com.example.taskflow.integration.storage;

import java.io.IOException;
import java.util.UUID;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;

/**
 * Production storage: stores objects in an S3-compatible bucket (Cloudflare R2,
 * AWS S3, Supabase Storage, Backblaze B2, or MinIO).
 */
@Service
@ConditionalOnProperty(name = "app.storage.provider", havingValue = "s3")
public class S3FileStorageService implements FileStorageService {

    private final S3Client s3Client;
    private final FileStorageProperties props;

    public S3FileStorageService(S3Client s3Client, FileStorageProperties props) {
        this.s3Client = s3Client;
        this.props = props;
    }

    @Override
    public StoredFile store(String folder, MultipartFile file) {
        String key = folder + "/" + UUID.randomUUID() + "-" + sanitize(file.getOriginalFilename());
        try (var in = file.getInputStream()) {
            s3Client.putObject(
                    PutObjectRequest.builder()
                            .bucket(props.getBucket())
                            .key(key)
                            .contentType(file.getContentType())
                            .contentLength(file.getSize())
                            .build(),
                    RequestBody.fromInputStream(in, file.getSize()));
        } catch (IOException e) {
            throw new IllegalStateException("Failed to read upload", e);
        }

        String url = props.getPublicBaseUrl().isBlank()
                ? key
                : props.getPublicBaseUrl().replaceAll("/+$", "") + "/" + key;
        return new StoredFile(key, url, file.getOriginalFilename(), file.getSize());
    }

    private String sanitize(String name) {
        if (name == null || name.isBlank()) {
            return "file";
        }
        return name.replaceAll("[^a-zA-Z0-9._-]", "_");
    }
}
