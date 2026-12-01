package br.ufpb.iago.backend.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record AttractionSlotRequestDTO(
        @NotNull(message = "A data/hora de início é obrigatória")
        LocalDateTime startAt,

        @NotNull(message = "A data/hora de término é obrigatória")
        LocalDateTime endAt,

        @NotNull(message = "A capacidade é obrigatória")
        @Min(value = 1, message = "A capacidade deve ser de pelo menos 1 vaga")
        Integer capacity,

        @PositiveOrZero(message = "O preço personalizado não pode ser negativo")
        BigDecimal priceOverride
) {}
