package br.ufpb.iago.backend.dto;

import br.ufpb.iago.backend.model.Status;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

public record ReservationResponseDTO(
        UUID id,
        UUID touristId,
        String touristName,
        UUID attractionId,
        String attractionTitle,
        UUID slotId,
        int quantity,
        BigDecimal unitPrice,
        BigDecimal totalAmount,
        Status status,
        LocalDateTime reservedFor,
        LocalDateTime expiresAt,
        LocalDateTime createdAt
) implements Serializable {

    public ReservationResponseDTO(
            UUID id,
            UUID touristId,
            String touristName,
            UUID attractionId,
            String attractionTitle,
            Status status,
            LocalDateTime reservedFor,
            LocalDateTime createdAt) {
        this(id, touristId, touristName, attractionId, attractionTitle,
                null, 1, BigDecimal.ZERO, BigDecimal.ZERO, status, reservedFor, null, createdAt);
    }
}
