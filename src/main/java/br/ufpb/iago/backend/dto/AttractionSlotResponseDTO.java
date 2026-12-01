package br.ufpb.iago.backend.dto;

import br.ufpb.iago.backend.model.AttractionSlot;
import br.ufpb.iago.backend.model.SlotStatus;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

public record AttractionSlotResponseDTO(
        UUID id,
        UUID attractionId,
        LocalDateTime startAt,
        LocalDateTime endAt,
        int capacity,
        int bookedSpots,
        int remainingSpots,
        BigDecimal effectivePrice,
        BigDecimal priceOverride,
        SlotStatus status
) implements Serializable {
    public static AttractionSlotResponseDTO from(AttractionSlot slot) {
        return new AttractionSlotResponseDTO(
                slot.getId(),
                slot.getAttraction().getId(),
                slot.getStartAt(),
                slot.getEndAt(),
                slot.getCapacity(),
                slot.getBookedSpots(),
                slot.getRemainingSpots(),
                slot.getEffectivePrice(),
                slot.getPriceOverride(),
                slot.getStatus()
        );
    }
}
