package br.ufpb.iago.backend.service;

import br.ufpb.iago.backend.dto.ReservationEventResponseDTO;
import br.ufpb.iago.backend.exception.ReservationNotFoundException;
import br.ufpb.iago.backend.model.ActorType;
import br.ufpb.iago.backend.model.Reservation;
import br.ufpb.iago.backend.model.ReservationEvent;
import br.ufpb.iago.backend.model.Status;
import br.ufpb.iago.backend.repository.ReservationEventRepository;
import br.ufpb.iago.backend.repository.ReservationRepository;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class ReservationAuditService {

    private final ReservationEventRepository eventRepository;
    private final ReservationRepository reservationRepository;

    public ReservationAuditService(ReservationEventRepository eventRepository,
                                   ReservationRepository reservationRepository) {
        this.eventRepository = eventRepository;
        this.reservationRepository = reservationRepository;
    }

    @Transactional
    public ReservationEvent record(Reservation reservation,
                                   String eventType,
                                   Status fromStatus,
                                   Status toStatus,
                                   ActorType actorType,
                                   UUID actorId,
                                   String reason,
                                   Map<String, Object> metadata) {
        ReservationEvent event = new ReservationEvent();
        event.setReservation(reservation);
        event.setEventType(eventType);
        event.setFromStatus(fromStatus);
        event.setToStatus(toStatus);
        event.setActorType(actorType);
        event.setActorId(actorId);
        event.setReason(reason);
        event.setMetadata(metadata);
        return eventRepository.save(event);
    }

    @Transactional(readOnly = true)
    public List<ReservationEventResponseDTO> findByReservation(UUID reservationId,
                                                               UUID userId,
                                                               boolean isAdmin) {
        Reservation reservation = reservationRepository.findById(reservationId)
                .orElseThrow(ReservationNotFoundException::new);

        boolean isTouristOwner = reservation.getTourist() != null
                && reservation.getTourist().getId().equals(userId);
        boolean isGuideOwner = reservation.getAttraction() != null
                && reservation.getAttraction().getGuide() != null
                && reservation.getAttraction().getGuide().getId().equals(userId);

        if (!isAdmin && !isTouristOwner && !isGuideOwner) {
            throw new AccessDeniedException("Você não tem permissão para consultar o histórico desta reserva");
        }

        return eventRepository.findByReservationIdOrderByCreatedAtAsc(reservationId).stream()
                .map(ReservationEventResponseDTO::from)
                .toList();
    }
}
