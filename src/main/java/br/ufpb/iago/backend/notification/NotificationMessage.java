package br.ufpb.iago.backend.notification;

import java.util.UUID;

public record NotificationMessage(
        String recipient,
        String subject,
        String bodyPreview,
        String eventType,
        UUID reservationId
) {
}
