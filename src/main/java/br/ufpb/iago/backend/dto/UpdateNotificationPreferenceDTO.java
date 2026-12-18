package br.ufpb.iago.backend.dto;

public record UpdateNotificationPreferenceDTO(
        boolean emailBookingConfirmed,
        boolean emailPaymentUpdates,
        boolean emailCancellations
) {
}
