package br.ufpb.iago.backend.dto;

import br.ufpb.iago.backend.model.NotificationChannel;
import br.ufpb.iago.backend.model.NotificationLog;
import br.ufpb.iago.backend.model.NotificationStatus;

import java.time.LocalDateTime;
import java.util.UUID;

public record NotificationLogResponseDTO(
        UUID id,
        UUID reservationId,
        String eventType,
        NotificationChannel channel,
        String subject,
        String bodyPreview,
        NotificationStatus status,
        String provider,
        LocalDateTime createdAt
) {
    public static NotificationLogResponseDTO from(NotificationLog log) {
        return new NotificationLogResponseDTO(
                log.getId(),
                log.getReservationId(),
                log.getEventType(),
                log.getChannel(),
                log.getSubject(),
                log.getBodyPreview(),
                log.getStatus(),
                log.getProvider(),
                log.getCreatedAt()
        );
    }
}
