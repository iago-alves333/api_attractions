package br.ufpb.iago.backend.messaging.contract;

import java.util.UUID;

public record ReservationEventPayloadV1(
        UUID reservationId,
        UUID touristId,
        String touristEmail,
        String touristName,
        String attractionTitle,
        String eventType,
        String reason
) {
}
