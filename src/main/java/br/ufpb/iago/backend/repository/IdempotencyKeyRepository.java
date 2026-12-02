package br.ufpb.iago.backend.repository;

import br.ufpb.iago.backend.model.IdempotencyKey;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;

public interface IdempotencyKeyRepository extends JpaRepository<IdempotencyKey, String> {
    long deleteByExpiresAtBefore(LocalDateTime cutoff);
}
