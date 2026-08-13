package com.example.taskflow.github.application;

import com.example.taskflow.github.domain.GithubWebhookEvent;
import com.example.taskflow.github.infrastructure.persistence.GithubWebhookEventRepository;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Dispatches verified GitHub webhook events to the sync service.
 *
 * <p>Idempotency: the {@code X-GitHub-Delivery} id is unique in
 * {@code github_webhook_events}; GitHub redelivers events on missed 2xx responses,
 * and duplicate deliveries are acknowledged without reprocessing.
 */
@Service
public class GithubWebhookService {

    private static final Logger log = LoggerFactory.getLogger(GithubWebhookService.class);

    private final GithubWebhookEventRepository eventRepository;
    private final GithubSyncService syncService;

    public GithubWebhookService(GithubWebhookEventRepository eventRepository, GithubSyncService syncService) {
        this.eventRepository = eventRepository;
        this.syncService = syncService;
    }

    /** Returns true if this delivery was processed (false = duplicate, already seen). */
    public boolean handle(String deliveryId, String eventType, String action, String rawPayload) {
        if (eventRepository.findByDeliveryId(deliveryId).isPresent()) {
            log.info("Duplicate GitHub webhook delivery ignored: {}", deliveryId);
            return false;
        }

        GithubWebhookEvent event = new GithubWebhookEvent();
        event.setDeliveryId(deliveryId);
        event.setEventType(eventType);
        event.setAction(action);
        event.setPayloadJson(rawPayload);
        event.setProcessed(false);
        event.setReceivedAt(LocalDateTime.now());
        eventRepository.save(event);

        try {
            Map<String, Object> payload = parse(rawPayload);
            switch (eventType) {
                case "ping" -> { /* connectivity check — nothing to do */ }
                case "installation" -> handleInstallation(action, payload);
                case "push" -> handlePush(payload);
                case "pull_request" -> handlePullRequest(payload);
                default -> log.debug("GitHub webhook event type '{}' ignored (action={})", eventType, action);
            }
            event.setProcessed(true);
            eventRepository.save(event);
            return true;
        } catch (Exception e) {
            log.error("Failed to process GitHub webhook delivery {} ({}): {}", deliveryId, eventType, e.getMessage(), e);
            return true; // acknowledge to GitHub; the raw payload is persisted for replay
        }
    }

    private void handleInstallation(String action, Map<String, Object> payload) {
        Object installation = payload.get("installation");
        if (installation instanceof Map<?, ?> inst) {
            Map<String, Object> installMap = (Map<String, Object>) inst;
            if ("created".equals(action) || "added".equals(action) || "reopened".equals(action)) {
                syncService.upsertInstallation(installMap);
            } else if ("deleted".equals(action) || "removed".equals(action) || "suspend".equals(action)) {
                Object id = installMap.get("id");
                if (id instanceof Number n) {
                    syncService.removeInstallation(n.longValue());
                }
            }
        }
    }

    private void handlePush(Map<String, Object> payload) {
        String repoFullName = repoFullName(payload);
        if (repoFullName == null) return;
        String ref = String.valueOf(payload.getOrDefault("ref", ""));
        String branch = ref.startsWith("refs/heads/") ? ref.substring("refs/heads/".length()) : null;
        List<Map<String, Object>> commits = payload.get("commits") instanceof List<?> list
                ? (List<Map<String, Object>>) (List<?>) list
                : List.of();
        syncService.upsertCommits(commits, repoFullName, branch);
    }

    private void handlePullRequest(Map<String, Object> payload) {
        String repoFullName = repoFullName(payload);
        if (repoFullName == null) return;
        if (payload.get("pull_request") instanceof Map<?, ?> pr) {
            syncService.upsertPullRequest((Map<String, Object>) pr, repoFullName);
        }
    }

    private String repoFullName(Map<String, Object> payload) {
        if (payload.get("repository") instanceof Map<?, ?> repo) {
            Object fullName = repo.get("full_name");
            return fullName != null ? String.valueOf(fullName) : null;
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parse(String raw) {
        try {
            return new com.fasterxml.jackson.databind.ObjectMapper().readValue(raw, Map.class);
        } catch (Exception e) {
            throw new GithubException("Invalid JSON webhook payload", e);
        }
    }
}
