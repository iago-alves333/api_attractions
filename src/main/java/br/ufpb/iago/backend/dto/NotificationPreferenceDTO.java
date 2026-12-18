package br.ufpb.iago.backend.dto;

import java.time.LocalDateTime;

public record NotificationPreferenceDTO(
        boolean emailBookingConfirmed,
        boolean emailPaymentUpdates,
        boolean emailCancellations,
        LocalDateTime updatedAt
) {
}
