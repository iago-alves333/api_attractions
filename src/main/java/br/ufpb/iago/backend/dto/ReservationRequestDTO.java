package br.ufpb.iago.backend.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.Min;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.UUID;

public record ReservationRequestDTO(
        UUID attractionId,

        @Schema(deprecated = true, description = "Campo legado. Utilize slotId para reservas com capacidade controlada e pagamento.")
        @Future(message = "A data da reserva deve ser no futuro")
        LocalDateTime reservedFor,

        UUID slotId,

        @Min(value = 1, message = "A quantidade de vagas deve ser pelo menos 1")
        Integer quantity
) implements Serializable {

    public ReservationRequestDTO(UUID attractionId, LocalDateTime reservedFor) {
        this(attractionId, reservedFor, null, 1);
    }

    public int effectiveQuantity() {
        return quantity != null ? quantity : 1;
    }
}