package br.ufpb.iago.backend.dto;

import br.ufpb.iago.backend.model.DlqMessage;
import br.ufpb.iago.backend.model.DlqStatus;

import java.time.LocalDateTime;
import java.util.UUID;

public record DlqMessageResponseDTO(
        UUID id,
        UUID eventId,
        String eventType,
        int eventVersion,
        String routingKey,
        String payload,
        String errorMessage,
        int retryCount,
        DlqStatus status,
        String traceparent,
        LocalDateTime createdAt,
        LocalDateTime reprocessedAt
) {
    public static DlqMessageResponseDTO from(DlqMessage entity) {
        return new DlqMessageResponseDTO(
                entity.getId(),
                entity.getEventId(),
                entity.getEventType(),
                entity.getEventVersion(),
                entity.getRoutingKey(),
                entity.getPayload(),
                entity.getErrorMessage(),
                entity.getRetryCount(),
                entity.getStatus(),
                entity.getTraceparent(),
                entity.getCreatedAt(),
                entity.getReprocessedAt()
        );
    }
}
