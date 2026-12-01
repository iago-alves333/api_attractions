package br.ufpb.iago.backend.dto;

import br.ufpb.iago.backend.model.ActorType;
import br.ufpb.iago.backend.model.ReservationEvent;
import br.ufpb.iago.backend.model.Status;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

public record ReservationEventResponseDTO(
        UUID id,
        UUID reservationId,
        String eventType,
        Status fromStatus,
        Status toStatus,
        ActorType actorType,
        UUID actorId,
        String reason,
        Map<String, Object> metadata,
        LocalDateTime createdAt
) implements Serializable {
    public static ReservationEventResponseDTO from(ReservationEvent event) {
        return new ReservationEventResponseDTO(
                event.getId(),
                event.getReservation().getId(),
                event.getEventType(),
                event.getFromStatus(),
                event.getToStatus(),
                event.getActorType(),
                event.getActorId(),
                event.getReason(),
                event.getMetadata(),
                event.getCreatedAt()
        );
    }
}
