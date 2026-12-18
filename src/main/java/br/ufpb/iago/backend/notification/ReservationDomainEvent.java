package br.ufpb.iago.backend.notification;

import java.util.UUID;

public record ReservationDomainEvent(
        UUID reservationId,
        UUID touristId,
        String touristEmail,
        String touristName,
        String attractionTitle,
        String eventType,
        String reason
) {
}
