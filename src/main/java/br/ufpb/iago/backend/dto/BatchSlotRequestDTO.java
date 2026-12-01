package br.ufpb.iago.backend.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Set;

public record BatchSlotRequestDTO(
        @NotNull(message = "A data inicial é obrigatória")
        LocalDate startDate,

        @NotNull(message = "A data final é obrigatória")
        LocalDate endDate,

        @NotEmpty(message = "Informe ao menos um dia da semana")
        Set<DayOfWeek> daysOfWeek,

        @NotEmpty(message = "Informe ao menos um horário de início")
        List<LocalTime> startTimes,

        @NotNull(message = "A duração em minutos é obrigatória")
        @Min(value = 15, message = "A duração mínima é de 15 minutos")
        @Max(value = 1440, message = "A duração máxima é de 24 horas")
        Integer durationMinutes,

        @NotNull(message = "A capacidade é obrigatória")
        @Min(value = 1, message = "A capacidade deve ser de pelo menos 1 vaga")
        Integer capacity,

        @PositiveOrZero(message = "O preço personalizado não pode ser negativo")
        BigDecimal priceOverride
) {}
