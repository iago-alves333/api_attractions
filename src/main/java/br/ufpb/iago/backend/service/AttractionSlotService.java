package br.ufpb.iago.backend.service;

import br.ufpb.iago.backend.dto.AttractionSlotRequestDTO;
import br.ufpb.iago.backend.dto.AttractionSlotResponseDTO;
import br.ufpb.iago.backend.dto.BatchSlotRequestDTO;
import br.ufpb.iago.backend.exception.AttractionNotFoundException;
import br.ufpb.iago.backend.exception.BusinessException;
import br.ufpb.iago.backend.exception.SlotNotFoundException;
import br.ufpb.iago.backend.model.ActorType;
import br.ufpb.iago.backend.model.Attraction;
import br.ufpb.iago.backend.model.AttractionSlot;
import br.ufpb.iago.backend.model.PaymentStatus;
import br.ufpb.iago.backend.model.Reservation;
import br.ufpb.iago.backend.model.SlotStatus;
import br.ufpb.iago.backend.model.Status;
import br.ufpb.iago.backend.repository.AttractionRepository;
import br.ufpb.iago.backend.repository.AttractionSlotRepository;
import br.ufpb.iago.backend.repository.ReservationRepository;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class AttractionSlotService {

    private static final long MAX_BATCH_DAYS = 90;
    private static final int MAX_BATCH_SLOTS = 200;

    private final AttractionRepository attractionRepository;
    private final AttractionSlotRepository slotRepository;
    private final ReservationRepository reservationRepository;
    private final PaymentService paymentService;
    private final ReservationAuditService auditService;

    public AttractionSlotService(AttractionRepository attractionRepository,
                                 AttractionSlotRepository slotRepository,
                                 ReservationRepository reservationRepository,
                                 PaymentService paymentService,
                                 ReservationAuditService auditService) {
        this.attractionRepository = attractionRepository;
        this.slotRepository = slotRepository;
        this.reservationRepository = reservationRepository;
        this.paymentService = paymentService;
        this.auditService = auditService;
    }

    @Transactional
    public AttractionSlotResponseDTO create(UUID attractionId,
                                            AttractionSlotRequestDTO dto,
                                            UUID userId,
                                            boolean isAdmin) {
        Attraction attraction = findAttractionAndCheckOwner(attractionId, userId, isAdmin);

        if (dto.startAt().isBefore(LocalDateTime.now())) {
            throw new BusinessException("A data/hora de início do horário deve estar no futuro");
        }
        if (!dto.endAt().isAfter(dto.startAt())) {
            throw new BusinessException("A data/hora de término deve ser posterior ao início");
        }
        if (slotRepository.existsByAttractionIdAndStartAt(attractionId, dto.startAt())) {
            throw new BusinessException("Já existe um horário cadastrado para esta atração nessa data/hora");
        }

        AttractionSlot slot = new AttractionSlot();
        slot.setAttraction(attraction);
        slot.setStartAt(dto.startAt());
        slot.setEndAt(dto.endAt());
        slot.setCapacity(dto.capacity());
        slot.setPriceOverride(dto.priceOverride());
        slot.setStatus(SlotStatus.OPEN);

        return AttractionSlotResponseDTO.from(slotRepository.save(slot));
    }

    @Transactional
    public List<AttractionSlotResponseDTO> createBatch(UUID attractionId,
                                                       BatchSlotRequestDTO dto,
                                                       UUID userId,
                                                       boolean isAdmin) {
        Attraction attraction = findAttractionAndCheckOwner(attractionId, userId, isAdmin);

        if (dto.endDate().isBefore(dto.startDate())) {
            throw new BusinessException("A data final deve ser igual ou posterior à data inicial");
        }
        long spanDays = ChronoUnit.DAYS.between(dto.startDate(), dto.endDate());
        if (spanDays > MAX_BATCH_DAYS) {
            throw new BusinessException("O intervalo máximo para geração em lote é de " + MAX_BATCH_DAYS + " dias");
        }

        LocalDateTime now = LocalDateTime.now();
        List<AttractionSlot> toCreate = new ArrayList<>();

        for (LocalDate date = dto.startDate(); !date.isAfter(dto.endDate()); date = date.plusDays(1)) {
            if (!dto.daysOfWeek().contains(date.getDayOfWeek())) {
                continue;
            }
            for (LocalTime time : dto.startTimes()) {
                LocalDateTime startAt = LocalDateTime.of(date, time);
                if (!startAt.isAfter(now)) {
                    continue;
                }
                if (slotRepository.existsByAttractionIdAndStartAt(attractionId, startAt)) {
                    continue;
                }

                AttractionSlot slot = new AttractionSlot();
                slot.setAttraction(attraction);
                slot.setStartAt(startAt);
                slot.setEndAt(startAt.plusMinutes(dto.durationMinutes()));
                slot.setCapacity(dto.capacity());
                slot.setPriceOverride(dto.priceOverride());
                slot.setStatus(SlotStatus.OPEN);
                toCreate.add(slot);

                if (toCreate.size() > MAX_BATCH_SLOTS) {
                    throw new BusinessException("Um lote pode gerar no máximo " + MAX_BATCH_SLOTS + " horários por vez");
                }
            }
        }

        if (toCreate.isEmpty()) {
            return List.of();
        }

        return slotRepository.saveAll(toCreate).stream()
                .map(AttractionSlotResponseDTO::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<AttractionSlotResponseDTO> findByAttraction(UUID attractionId,
                                                            LocalDateTime from,
                                                            LocalDateTime to) {
        if (!attractionRepository.existsById(attractionId)) {
            throw new AttractionNotFoundException();
        }
        LocalDateTime effectiveFrom = from != null ? from : LocalDateTime.now();
        List<AttractionSlot> slots = to != null
                ? slotRepository.findByAttractionIdAndStartAtBetweenOrderByStartAtAsc(attractionId, effectiveFrom, to)
                : slotRepository.findByAttractionIdAndStartAtGreaterThanEqualOrderByStartAtAsc(attractionId, effectiveFrom);

        return slots.stream()
                .map(AttractionSlotResponseDTO::from)
                .toList();
    }

    @Transactional
    public AttractionSlotResponseDTO cancel(UUID attractionId,
                                            UUID slotId,
                                            UUID userId,
                                            boolean isAdmin) {
        findAttractionAndCheckOwner(attractionId, userId, isAdmin);

        AttractionSlot slot = slotRepository.findByIdWithLock(slotId)
                .orElseThrow(SlotNotFoundException::new);

        if (!slot.getAttraction().getId().equals(attractionId)) {
            throw new SlotNotFoundException();
        }
        if (slot.getStatus() == SlotStatus.CANCELLED) {
            throw new BusinessException("Este horário já está cancelado");
        }

        ActorType actorType = isAdmin ? ActorType.ADMIN : ActorType.GUIDE;
        if (reservationRepository != null) {
            List<Reservation> activeReservations = reservationRepository.findBySlotIdAndStatusIn(
                    slotId, List.of(Status.PENDING_PAYMENT, Status.CONFIRMED)
            );
            for (Reservation res : activeReservations) {
                Status previous = res.getStatus();
                boolean refunded = false;
                if (paymentService != null) {
                    if (previous == Status.CONFIRMED
                            && res.getTotalAmount() != null
                            && res.getTotalAmount().compareTo(BigDecimal.ZERO) > 0) {
                        refunded = paymentService.refundConfirmedReservation(
                                res, actorType, userId, "Reembolso automático por cancelamento da turma pelo guia"
                        );
                    } else if (previous == Status.PENDING_PAYMENT) {
                        paymentService.cancelOpenPayments(res.getId(), PaymentStatus.CANCELLED);
                    }
                }
                res.setStatus(Status.CANCELLED);
                res.setCancelledAt(LocalDateTime.now());
                reservationRepository.save(res);

                if (auditService != null) {
                    auditService.record(
                            res,
                            "CANCELLED_BY_GUIDE_SLOT",
                            previous,
                            Status.CANCELLED,
                            actorType,
                            userId,
                            "Turma cancelada pelo guia",
                            Map.of("slotId", slotId.toString(), "refunded", refunded)
                    );
                }
            }
        }

        slot.setBookedSpots(0);
        slot.setStatus(SlotStatus.CANCELLED);
        return AttractionSlotResponseDTO.from(slotRepository.save(slot));
    }

    private Attraction findAttractionAndCheckOwner(UUID attractionId, UUID userId, boolean isAdmin) {
        Attraction attraction = attractionRepository.findById(attractionId)
                .orElseThrow(AttractionNotFoundException::new);

        if (!isAdmin && (attraction.getGuide() == null || !attraction.getGuide().getId().equals(userId))) {
            throw new AccessDeniedException("Apenas o guia da atração pode gerenciar seus horários");
        }
        return attraction;
    }
}
