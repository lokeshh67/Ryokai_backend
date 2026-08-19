package com.example.taskflow.integration.storage;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Binds the {@code app.storage.*} properties (see application-prod.yml).
 */
@Component
@ConfigurationProperties(prefix = "app.storage")
public class FileStorageProperties {

    /** Storage backend: "local" (dev/filesystem) or "r2" (Cloudflare R2, S3-compatible). */
    private String provider = "local";

    private String bucket = "";
    private String endpoint = "";
    private String region = "auto";
    private String accessKey = "";
    private String secretKey = "";

    /** Public base URL prefix for stored objects, e.g. https://<bucket>.<account>.r2.dev */
    private String publicBaseUrl = "";

    /** Filesystem directory used when provider=local. */
    private String localDir = "./storage";

    public String getProvider() {
        return provider;
    }

    public void setProvider(String provider) {
        this.provider = provider;
    }

    public String getBucket() {
        return bucket;
    }

    public void setBucket(String bucket) {
        this.bucket = bucket;
    }

    public String getEndpoint() {
        return endpoint;
    }

    public void setEndpoint(String endpoint) {
        this.endpoint = endpoint;
    }

    public String getRegion() {
        return region;
    }

    public void setRegion(String region) {
        this.region = region;
    }

    public String getAccessKey() {
        return accessKey;
    }

    public void setAccessKey(String accessKey) {
        this.accessKey = accessKey;
    }

    public String getSecretKey() {
        return secretKey;
    }

    public void setSecretKey(String secretKey) {
        this.secretKey = secretKey;
    }

    public String getPublicBaseUrl() {
        return publicBaseUrl;
    }

    public void setPublicBaseUrl(String publicBaseUrl) {
        this.publicBaseUrl = publicBaseUrl;
    }

    public String getLocalDir() {
        return localDir;
    }

    public void setLocalDir(String localDir) {
        this.localDir = localDir;
    }
}
