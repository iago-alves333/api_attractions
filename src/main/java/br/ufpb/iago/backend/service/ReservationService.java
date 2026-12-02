package br.ufpb.iago.backend.service;

import br.ufpb.iago.backend.dto.ReservationRequestDTO;
import br.ufpb.iago.backend.dto.ReservationResponseDTO;
import br.ufpb.iago.backend.exception.AttractionNotFoundException;
import br.ufpb.iago.backend.exception.BusinessException;
import br.ufpb.iago.backend.exception.DuplicateReservationException;
import br.ufpb.iago.backend.exception.InvalidReservationStateException;
import br.ufpb.iago.backend.exception.NoAvailableSpotsException;
import br.ufpb.iago.backend.exception.ReservationDateInPastException;
import br.ufpb.iago.backend.exception.ReservationNotFoundException;
import br.ufpb.iago.backend.exception.SelfReservationException;
import br.ufpb.iago.backend.exception.SlotNotFoundException;
import br.ufpb.iago.backend.exception.UserNotFoundException;
import br.ufpb.iago.backend.mapper.ReservationMapper;
import br.ufpb.iago.backend.metrics.ProMetrics;
import br.ufpb.iago.backend.model.ActorType;
import br.ufpb.iago.backend.model.Attraction;
import br.ufpb.iago.backend.model.AttractionSlot;
import br.ufpb.iago.backend.model.Reservation;
import br.ufpb.iago.backend.model.SlotStatus;
import br.ufpb.iago.backend.model.Status;
import br.ufpb.iago.backend.model.User;
import br.ufpb.iago.backend.repository.AttractionRepository;
import br.ufpb.iago.backend.repository.AttractionSlotRepository;
import br.ufpb.iago.backend.repository.ReservationRepository;
import br.ufpb.iago.backend.repository.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class ReservationService {

    private static final String CREATE_ENDPOINT = "POST /api/v1/reservations";

    private final ReservationRepository reservationRepository;
    private final AttractionRepository attractionRepository;
    private final AttractionSlotRepository slotRepository;
    private final UserRepository userRepository;
    private final ReservationMapper reservationMapper;
    private final ReservationAuditService auditService;
    private final IdempotencyService idempotencyService;
    private final PaymentService paymentService;
    private final long holdMinutes;
    private final long refundWindowHours;
    private ProMetrics proMetrics;

    @Autowired
    public ReservationService(ReservationRepository reservationRepository,
                              AttractionRepository attractionRepository,
                              AttractionSlotRepository slotRepository,
                              UserRepository userRepository,
                              ReservationMapper reservationMapper,
                              ReservationAuditService auditService,
                              IdempotencyService idempotencyService,
                              PaymentService paymentService,
                              @Value("${titureco.reservation.hold-minutes:15}") long holdMinutes,
                              @Value("${titureco.reservation.refund-window-hours:24}") long refundWindowHours) {
        this.reservationRepository = reservationRepository;
        this.attractionRepository = attractionRepository;
        this.slotRepository = slotRepository;
        this.userRepository = userRepository;
        this.reservationMapper = reservationMapper;
        this.auditService = auditService;
        this.idempotencyService = idempotencyService;
        this.paymentService = paymentService;
        this.holdMinutes = holdMinutes > 0 ? holdMinutes : 15;
        this.refundWindowHours = refundWindowHours >= 0 ? refundWindowHours : 24;
    }

    @Autowired(required = false)
    public void setProMetrics(ProMetrics proMetrics) {
        this.proMetrics = proMetrics;
    }

    // ─── CREATE ───────────────────────────────────────────────────────────────

    @Transactional
    public ReservationResponseDTO create(ReservationRequestDTO dto, UUID touristId) {
        return create(dto, touristId, null);
    }

    @Transactional
    public ReservationResponseDTO create(ReservationRequestDTO dto, UUID touristId, String idempotencyKey) {
        if (idempotencyService != null && idempotencyKey != null && !idempotencyKey.isBlank()) {
            return idempotencyService.execute(
                    idempotencyKey,
                    touristId,
                    CREATE_ENDPOINT,
                    dto,
                    HttpStatus.CREATED.value(),
                    ReservationResponseDTO.class,
                    () -> createInternal(dto, touristId)
            );
        }
        return createInternal(dto, touristId);
    }

    private ReservationResponseDTO createInternal(ReservationRequestDTO dto, UUID touristId) {
        if (dto.slotId() != null) {
            return createForSlot(dto, touristId);
        }
        return createLegacy(dto, touristId);
    }

    private ReservationResponseDTO createForSlot(ReservationRequestDTO dto, UUID touristId) {
        User tourist = userRepository.findById(touristId)
                .orElseThrow(UserNotFoundException::new);

        AttractionSlot slot = slotRepository.findByIdWithLock(dto.slotId())
                .orElseThrow(SlotNotFoundException::new);

        Attraction attraction = slot.getAttraction();
        if (dto.attractionId() != null && !attraction.getId().equals(dto.attractionId())) {
            throw new SlotNotFoundException();
        }
        if (slot.getStatus() != SlotStatus.OPEN) {
            throw new BusinessException("Este horário foi cancelado e não aceita novas reservas");
        }
        if (!slot.getStartAt().isAfter(LocalDateTime.now())) {
            throw new ReservationDateInPastException();
        }
        if (attraction.getGuide() != null && attraction.getGuide().getId().equals(touristId)) {
            throw new SelfReservationException();
        }

        int quantity = dto.effectiveQuantity();
        if (slot.getBookedSpots() + quantity > slot.getCapacity()) {
            if (proMetrics != null) proMetrics.recordOversellRejected();
            throw new NoAvailableSpotsException();
        }
        if (reservationRepository.existsByTouristIdAndSlotIdAndStatus(touristId, slot.getId(), Status.PENDING_PAYMENT)) {
            throw new DuplicateReservationException();
        }

        slot.bookSpots(quantity);
        slotRepository.save(slot);

        BigDecimal unitPrice = slot.getEffectivePrice();
        BigDecimal totalAmount = unitPrice.multiply(BigDecimal.valueOf(quantity));
        boolean isFree = totalAmount.compareTo(BigDecimal.ZERO) == 0;

        Reservation reservation = new Reservation();
        reservation.setTourist(tourist);
        reservation.setAttraction(attraction);
        reservation.setSlot(slot);
        reservation.setQuantity(quantity);
        reservation.setUnitPrice(unitPrice);
        reservation.setTotalAmount(totalAmount);
        reservation.setReservedFor(slot.getStartAt());
        reservation.setStatus(isFree ? Status.CONFIRMED : Status.PENDING_PAYMENT);
        reservation.setExpiresAt(isFree ? null : LocalDateTime.now().plusMinutes(holdMinutes));

        Reservation saved = reservationRepository.save(reservation);
        if (proMetrics != null) proMetrics.recordReservationCreated(isFree);

        recordEvent(
                saved,
                isFree ? "CREATED_FREE_CONFIRMED" : "HOLD_CREATED",
                null,
                saved.getStatus(),
                ActorType.TOURIST,
                touristId,
                isFree ? "Passeio gratuito confirmado automaticamente" : "Vagas reservadas aguardando pagamento",
                Map.of(
                        "slotId", slot.getId().toString(),
                        "quantity", quantity,
                        "totalAmount", totalAmount.toPlainString()
                )
        );

        return reservationMapper.toResponseDTO(saved);
    }

    private ReservationResponseDTO createLegacy(ReservationRequestDTO dto, UUID touristId) {
        if (dto.attractionId() == null) {
            throw new BusinessException("Informe o slotId ou o attractionId para criar a reserva");
        }
        if (dto.reservedFor() == null) {
            throw new BusinessException("A data/hora da reserva é obrigatória quando nenhum horário (slotId) é informado");
        }

        User tourist = userRepository.findById(touristId)
                .orElseThrow(UserNotFoundException::new);

        Attraction attraction = attractionRepository.findByIdWithLock(dto.attractionId())
                .orElseThrow(AttractionNotFoundException::new);

        if (dto.reservedFor().isBefore(LocalDateTime.now())) {
            throw new ReservationDateInPastException();
        }

        LocalDateTime startOfDay = dto.reservedFor().toLocalDate().atStartOfDay();
        LocalDateTime endOfDay = dto.reservedFor().toLocalDate().atTime(LocalTime.MAX);
        long activeReservations = reservationRepository.countByAttractionIdAndStatusInAndReservedForBetween(
                attraction.getId(),
                List.of(Status.PENDING, Status.PENDING_PAYMENT, Status.CONFIRMED),
                startOfDay,
                endOfDay
        );

        if (activeReservations >= attraction.getAvailableSpots()) {
            throw new NoAvailableSpotsException();
        }

        if (attraction.getGuide() != null && attraction.getGuide().getId().equals(touristId)) {
            throw new SelfReservationException();
        }

        if (reservationRepository.existsByTouristAndAttractionAndStatus(tourist, attraction, Status.PENDING)) {
            throw new DuplicateReservationException();
        }

        BigDecimal price = attraction.getPrice() != null ? attraction.getPrice() : BigDecimal.ZERO;

        Reservation reservation = new Reservation();
        reservation.setTourist(tourist);
        reservation.setAttraction(attraction);
        reservation.setQuantity(dto.effectiveQuantity());
        reservation.setUnitPrice(price);
        reservation.setTotalAmount(price.multiply(BigDecimal.valueOf(dto.effectiveQuantity())));
        reservation.setReservedFor(dto.reservedFor());
        reservation.setStatus(Status.PENDING);

        Reservation saved = reservationRepository.save(reservation);
        recordEvent(saved, "CREATED", null, Status.PENDING, ActorType.TOURIST, touristId, null, null);
        return reservationMapper.toResponseDTO(saved);
    }

    // ─── READ ─────────────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public Page<ReservationResponseDTO> findAllByTourist(UUID touristId, Pageable pageable) {
        return reservationRepository.findAllByTouristId(touristId, pageable)
                .map(reservationMapper::toResponseDTO);
    }

    @Transactional(readOnly = true)
    public ReservationResponseDTO findById(UUID id, UUID touristId) {
        Reservation reservation = reservationRepository.findById(id)
                .orElseThrow(ReservationNotFoundException::new);

        if (!reservation.getTourist().getId().equals(touristId)) {
            throw new AccessDeniedException("Acesso negado a esta reserva");
        }

        return reservationMapper.toResponseDTO(reservation);
    }

    // ─── CANCEL ───────────────────────────────────────────────────────────────

    @Transactional
    public ReservationResponseDTO cancel(UUID id, UUID touristId) {
        Reservation reservation = reservationRepository.findById(id)
                .orElseThrow(ReservationNotFoundException::new);

        if (!reservation.getTourist().getId().equals(touristId)) {
            throw new AccessDeniedException("Você não tem permissão para cancelar esta reserva");
        }

        Status previousStatus = reservation.getStatus();
        if (previousStatus != Status.PENDING
                && previousStatus != Status.PENDING_PAYMENT
                && previousStatus != Status.CONFIRMED) {
            throw new InvalidReservationStateException("Apenas reservas pendentes ou confirmadas podem ser canceladas");
        }

        if (reservation.getSlot() != null) {
            AttractionSlot lockedSlot = slotRepository.findByIdWithLock(reservation.getSlot().getId())
                    .orElseThrow(SlotNotFoundException::new);
            lockedSlot.releaseSpots(reservation.getQuantity());
            slotRepository.save(lockedSlot);
        }

        boolean refunded = false;
        String eventType = "CANCELLED_BY_TOURIST";
        String reason = "Cancelamento solicitado pelo turista";

        if (paymentService != null) {
            if (previousStatus == Status.PENDING_PAYMENT) {
                paymentService.cancelOpenPayments(reservation.getId(), br.ufpb.iago.backend.model.PaymentStatus.CANCELLED);
            } else if (previousStatus == Status.CONFIRMED
                    && reservation.getTotalAmount() != null
                    && reservation.getTotalAmount().compareTo(BigDecimal.ZERO) > 0) {
                LocalDateTime refundDeadline = reservation.getReservedFor().minusHours(refundWindowHours);
                if (!LocalDateTime.now().isAfter(refundDeadline)) {
                    refunded = paymentService.refundConfirmedReservation(
                            reservation,
                            ActorType.TOURIST,
                            touristId,
                            "Reembolso automático dentro da janela de " + refundWindowHours + "h"
                    );
                    eventType = refunded ? "CANCELLED_WITH_REFUND" : "CANCELLED_BY_TOURIST";
                    reason = refunded
                            ? "Cancelamento com reembolso automático integral"
                            : "Cancelamento solicitado pelo turista";
                } else {
                    eventType = "CANCELLED_NO_REFUND";
                    reason = "Cancelamento fora da janela de " + refundWindowHours + "h (sem reembolso automático)";
                }
            }
        }

        reservation.setStatus(Status.CANCELLED);
        reservation.setCancelledAt(LocalDateTime.now());
        Reservation saved = reservationRepository.save(reservation);

        recordEvent(
                saved,
                eventType,
                previousStatus,
                Status.CANCELLED,
                ActorType.TOURIST,
                touristId,
                reason,
                Map.of("refunded", refunded)
        );

        return reservationMapper.toResponseDTO(saved);
    }

    // ─── CONFIRM ──────────────────────────────────────────────────────────────

    @Transactional
    public ReservationResponseDTO confirm(UUID id, UUID guideId) {
        return confirm(id, guideId, false);
    }

    @Transactional
    public ReservationResponseDTO confirm(UUID id, UUID userId, boolean isAdmin) {
        Reservation reservation = reservationRepository.findById(id)
                .orElseThrow(ReservationNotFoundException::new);

        Attraction attraction = reservation.getAttraction();
        if (!isAdmin && (attraction.getGuide() == null || !attraction.getGuide().getId().equals(userId))) {
            throw new AccessDeniedException("Apenas o guia da atração pode confirmar esta reserva");
        }

        Status previousStatus = reservation.getStatus();
        if (previousStatus == Status.PENDING_PAYMENT
                && reservation.getTotalAmount() != null
                && reservation.getTotalAmount().compareTo(BigDecimal.ZERO) > 0
                && userId != null) {
            throw new InvalidReservationStateException(
                    "Reservas pagas são confirmadas automaticamente após a aprovação do pagamento"
            );
        }

        if (previousStatus != Status.PENDING && previousStatus != Status.PENDING_PAYMENT) {
            throw new InvalidReservationStateException("Apenas reservas pendentes podem ser confirmadas");
        }

        reservation.setStatus(Status.CONFIRMED);
        reservation.setExpiresAt(null);
        Reservation saved = reservationRepository.save(reservation);

        recordEvent(
                saved,
                "CONFIRMED",
                previousStatus,
                Status.CONFIRMED,
                userId == null ? ActorType.WEBHOOK : (isAdmin ? ActorType.ADMIN : ActorType.GUIDE),
                userId,
                null,
                null
        );

        return reservationMapper.toResponseDTO(saved);
    }

    // ─── COMPLETE ─────────────────────────────────────────────────────────────

    @Transactional
    public ReservationResponseDTO complete(UUID id, UUID guideId) {
        return complete(id, guideId, false);
    }

    @Transactional
    public ReservationResponseDTO complete(UUID id, UUID userId, boolean isAdmin) {
        Reservation reservation = reservationRepository.findById(id)
                .orElseThrow(ReservationNotFoundException::new);

        Attraction attraction = reservation.getAttraction();
        if (!isAdmin && (attraction.getGuide() == null || !attraction.getGuide().getId().equals(userId))) {
            throw new AccessDeniedException("Apenas o guia da atração pode completar esta reserva");
        }

        if (reservation.getStatus() != Status.CONFIRMED) {
            throw new InvalidReservationStateException("Apenas reservas confirmadas podem ser completadas");
        }

        reservation.setStatus(Status.COMPLETED);
        Reservation saved = reservationRepository.save(reservation);

        recordEvent(
                saved,
                "COMPLETED",
                Status.CONFIRMED,
                Status.COMPLETED,
                isAdmin ? ActorType.ADMIN : ActorType.GUIDE,
                userId,
                null,
                null
        );

        return reservationMapper.toResponseDTO(saved);
    }

    // ─── GUIDE READ ──────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public Page<ReservationResponseDTO> findAllByGuide(UUID guideId, Pageable pageable) {
        return reservationRepository.findAllByAttractionGuideId(guideId, pageable)
                .map(reservationMapper::toResponseDTO);
    }

    @Transactional(readOnly = true)
    public Page<ReservationResponseDTO> findAllByAttraction(UUID attractionId, UUID guideId, Pageable pageable) {
        return findAllByAttraction(attractionId, guideId, false, pageable);
    }

    @Transactional(readOnly = true)
    public Page<ReservationResponseDTO> findAllByAttraction(UUID attractionId, UUID userId, boolean isAdmin, Pageable pageable) {
        Attraction attraction = attractionRepository.findById(attractionId)
                .orElseThrow(AttractionNotFoundException::new);

        if (!isAdmin && (attraction.getGuide() == null || !attraction.getGuide().getId().equals(userId))) {
            throw new AccessDeniedException("Apenas o guia da atração pode ver suas reservas");
        }

        return reservationRepository.findAllByAttractionId(attractionId, pageable)
                .map(reservationMapper::toResponseDTO);
    }

    private void recordEvent(Reservation reservation,
                             String eventType,
                             Status fromStatus,
                             Status toStatus,
                             ActorType actorType,
                             UUID actorId,
                             String reason,
                             Map<String, Object> metadata) {
        if (auditService != null) {
            auditService.record(reservation, eventType, fromStatus, toStatus, actorType, actorId, reason, metadata);
        }
    }
}