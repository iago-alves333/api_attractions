package br.ufpb.iago.backend.repository;

import br.ufpb.iago.backend.model.WebhookEvent;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface WebhookEventRepository extends JpaRepository<WebhookEvent, UUID> {
    boolean existsByProviderAndProviderEventId(String provider, String providerEventId);
}
