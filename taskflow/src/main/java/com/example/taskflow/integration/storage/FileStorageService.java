package com.example.taskflow.integration.storage;

import org.springframework.web.multipart.MultipartFile;

/**
 * Abstraction over file storage so the rest of the app never knows whether a
 * file lands on the local filesystem (dev) or in an S3-compatible bucket such
 * as Cloudflare R2 (production).
 */
public interface FileStorageService {

    /**
     * Stores the file under the given folder prefix (e.g. "evidence/42").
     *
     * @return the stored object's key and public URL.
     */
    StoredFile store(String folder, MultipartFile file);
}
