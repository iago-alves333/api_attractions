package br.ufpb.iago.backend.dto;

import java.time.LocalDateTime;
import java.util.List;

public record UserDataExportDTO(
        LocalDateTime exportedAt,
        UserResponseDTO profile,
        NotificationPreferenceDTO notificationPreferences,
        List<ReservationResponseDTO> reservations,
        List<ReviewResponseDTO> reviews,
        List<NotificationLogResponseDTO> notifications
) {
}
