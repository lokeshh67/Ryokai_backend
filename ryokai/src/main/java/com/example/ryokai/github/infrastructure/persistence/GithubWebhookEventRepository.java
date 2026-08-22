package com.example.ryokai.github.infrastructure.persistence;

import com.example.ryokai.github.domain.GithubWebhookEvent;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface GithubWebhookEventRepository extends JpaRepository<GithubWebhookEvent, Long> {

    Optional<GithubWebhookEvent> findByDeliveryId(String deliveryId);
}
