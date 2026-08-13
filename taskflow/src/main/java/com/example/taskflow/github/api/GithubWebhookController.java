package com.example.taskflow.github.api;

import com.example.taskflow.github.application.GithubException;
import com.example.taskflow.github.application.GithubProperties;
import com.example.taskflow.github.application.GithubWebhookService;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Public GitHub webhook endpoint. Authentication is the {@code X-Hub-Signature-256}
 * HMAC over the raw request body with the configured webhook secret — the same spirit
 * as the other public endpoints in this codebase. Always answers quickly (GitHub
 * expects a 2xx within 10s); heavy work happens in {@link GithubWebhookService}.
 */
@RestController
@RequestMapping("/api/v1/github/webhook")
public class GithubWebhookController {

    private static final Logger log = LoggerFactory.getLogger(GithubWebhookController.class);

    private final GithubWebhookService webhookService;
    private final GithubProperties properties;

    public GithubWebhookController(GithubWebhookService webhookService, GithubProperties properties) {
        this.webhookService = webhookService;
        this.properties = properties;
    }

    @PostMapping
    public ResponseEntity<Map<String, Object>> handle(
            @RequestHeader(value = "X-GitHub-Delivery", required = false) String deliveryId,
            @RequestHeader(value = "X-GitHub-Event", required = false) String eventType,
            @RequestHeader(value = "X-GitHub-Hook-ID", required = false) String hookId,
            @RequestHeader(value = "X-Hub-Signature-256", required = false) String signature,
            HttpServletRequest request) throws IOException {

        byte[] body = request.getInputStream().readAllBytes();

        if (deliveryId == null || eventType == null || signature == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", "missing_webhook_headers"));
        }
        if (!verifySignature(signature, body)) {
            log.warn("GitHub webhook signature mismatch (delivery={}, event={})", deliveryId, eventType);
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", "invalid_signature"));
        }

        String action = null;
        try {
            Map<String, Object> payload =
                    new com.fasterxml.jackson.databind.ObjectMapper().readValue(body, Map.class);
            Object actionValue = payload.get("action");
            action = actionValue != null ? String.valueOf(actionValue) : null;
        } catch (Exception ignored) {
            // action is best-effort only; the raw payload is persisted by the service
        }

        boolean processed = webhookService.handle(
                deliveryId, eventType, action, new String(body, StandardCharsets.UTF_8));
        return ResponseEntity.ok(Map.of(
                "status", "ok",
                "event", eventType,
                "processed", processed));
    }

    private boolean verifySignature(String signature, byte[] body) {
        String secret = properties.webhookSecret();
        if (secret == null || secret.isBlank()) {
            log.warn("GitHub webhook secret not configured — rejecting webhook");
            return false;
        }
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] expected = mac.doFinal(body);
            String expectedHex = "sha256=" + HexFormat.of().formatHex(expected);
            return MessageDigest.isEqual(
                    expectedHex.getBytes(StandardCharsets.UTF_8),
                    signature.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            log.error("Webhook signature verification failed", e);
            return false;
        }
    }

    @org.springframework.web.bind.annotation.ExceptionHandler(GithubException.class)
    public ResponseEntity<Map<String, String>> handleException(GithubException e) {
        return ResponseEntity.badRequest()
                .body(Map.of("error", "github_error", "message", e.getMessage()));
    }
}
