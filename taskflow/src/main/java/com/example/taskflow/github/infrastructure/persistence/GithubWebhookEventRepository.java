package com.example.taskflow.github.infrastructure.persistence;

import com.example.taskflow.github.domain.GithubWebhookEvent;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface GithubWebhookEventRepository extends JpaRepository<GithubWebhookEvent, Long> {

    Optional<GithubWebhookEvent> findByDeliveryId(String deliveryId);
}
