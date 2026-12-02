package br.ufpb.iago.backend.service;

import br.ufpb.iago.backend.exception.BusinessException;
import br.ufpb.iago.backend.model.IdempotencyKey;
import br.ufpb.iago.backend.repository.IdempotencyKeyRepository;
import br.ufpb.iago.backend.security.HashUtils;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

@Service
public class IdempotencyService {

    private static final long TTL_HOURS = 24;

    private final IdempotencyKeyRepository repository;
    private final ObjectMapper objectMapper;

    public IdempotencyService(IdempotencyKeyRepository repository, ObjectMapper objectMapper) {
        this.repository = repository;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public <T> T execute(String rawKey,
                         UUID userId,
                         String endpoint,
                         Object requestPayload,
                         int successStatus,
                         Class<T> responseType,
                         Supplier<T> action) {
        if (rawKey == null || rawKey.isBlank()) {
            return action.get();
        }
        String key = rawKey.trim();
        if (key.length() > 128) {
            throw new BusinessException("Cabeçalho Idempotency-Key excede o limite de 128 caracteres");
        }

        String requestHash = HashUtils.sha256(serialize(requestPayload));
        Optional<IdempotencyKey> existingOpt = repository.findById(key);

        if (existingOpt.isPresent()) {
            IdempotencyKey existing = existingOpt.get();
            if (existing.getExpiresAt().isAfter(LocalDateTime.now())) {
                if (!existing.getUserId().equals(userId)
                        || !existing.getEndpoint().equals(endpoint)
                        || !existing.getRequestHash().equals(requestHash)) {
                    throw new BusinessException("Idempotency-Key já utilizada com parâmetros diferentes");
                }
                return deserialize(existing.getResponseBody(), responseType);
            }
            repository.delete(existing);
            repository.flush();
        }

        T result = action.get();

        IdempotencyKey record = new IdempotencyKey();
        record.setKey(key);
        record.setUserId(userId);
        record.setEndpoint(endpoint);
        record.setRequestHash(requestHash);
        record.setResponseStatus(successStatus);
        record.setResponseBody(serialize(result));
        record.setExpiresAt(LocalDateTime.now().plusHours(TTL_HOURS));
        repository.save(record);

        return result;
    }

    private String serialize(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Falha ao serializar payload de idempotência", e);
        }
    }

    private <T> T deserialize(String json, Class<T> type) {
        try {
            return objectMapper.readValue(json, type);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Falha ao desserializar resposta idempotente", e);
        }
    }
}
