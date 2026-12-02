package br.ufpb.iago.backend.service;

import br.ufpb.iago.backend.metrics.ProMetrics;
import br.ufpb.iago.backend.model.ActorType;
import br.ufpb.iago.backend.model.AttractionSlot;
import br.ufpb.iago.backend.model.PaymentStatus;
import br.ufpb.iago.backend.model.Reservation;
import br.ufpb.iago.backend.model.Status;
import br.ufpb.iago.backend.repository.AttractionSlotRepository;
import br.ufpb.iago.backend.repository.IdempotencyKeyRepository;
import br.ufpb.iago.backend.repository.ReservationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Service
public class ReservationExpirationJob {

    private static final Logger log = LoggerFactory.getLogger(ReservationExpirationJob.class);
    private static final int BATCH_SIZE = 50;

    private final ReservationRepository reservationRepository;
    private final AttractionSlotRepository slotRepository;
    private final ReservationAuditService auditService;
    private final IdempotencyKeyRepository idempotencyKeyRepository;
    private final PaymentService paymentService;
    private ProMetrics proMetrics;

    public ReservationExpirationJob(ReservationRepository reservationRepository,
                                    AttractionSlotRepository slotRepository,
                                    ReservationAuditService auditService,
                                    IdempotencyKeyRepository idempotencyKeyRepository,
                                    PaymentService paymentService) {
        this.reservationRepository = reservationRepository;
        this.slotRepository = slotRepository;
        this.auditService = auditService;
        this.idempotencyKeyRepository = idempotencyKeyRepository;
        this.paymentService = paymentService;
    }

    @Autowired(required = false)
    public void setProMetrics(ProMetrics proMetrics) {
        this.proMetrics = proMetrics;
    }

    @Scheduled(fixedDelayString = "${titureco.reservation.expiration-poll-ms:30000}")
    @Transactional
    public int expirePendingHolds() {
        LocalDateTime now = LocalDateTime.now();
        List<Reservation> expired = reservationRepository.findExpiredPendingPaymentForUpdate(now, BATCH_SIZE);
        if (expired.isEmpty()) {
            return 0;
        }

        for (Reservation reservation : expired) {
            if (reservation.getSlot() != null) {
                AttractionSlot lockedSlot = slotRepository.findByIdWithLock(reservation.getSlot().getId())
                        .orElse(null);
                if (lockedSlot != null) {
                    lockedSlot.releaseSpots(reservation.getQuantity());
                    slotRepository.save(lockedSlot);
                }
            }

            if (paymentService != null) {
                paymentService.cancelOpenPayments(reservation.getId(), PaymentStatus.EXPIRED);
            }

            reservation.setStatus(Status.EXPIRED);
            reservationRepository.save(reservation);

            auditService.record(
                    reservation,
                    "HOLD_EXPIRED",
                    Status.PENDING_PAYMENT,
                    Status.EXPIRED,
                    ActorType.SYSTEM,
                    null,
                    "Tempo limite de pagamento expirado",
                    Map.of("releasedSpots", reservation.getQuantity())
            );
        }

        if (proMetrics != null) {
            proMetrics.recordReservationsExpired(expired.size());
        }
        log.info("Expiradas {} reserva(s) pendente(s) de pagamento com liberação de vagas", expired.size());
        return expired.size();
    }

    @Scheduled(cron = "0 0 * * * *")
    @Transactional
    public void cleanupExpiredIdempotencyKeys() {
        long removed = idempotencyKeyRepository.deleteByExpiresAtBefore(LocalDateTime.now());
        if (removed > 0) {
            log.info("Removidas {} chave(s) de idempotência expirada(s)", removed);
        }
    }
}
