package br.ufpb.iago.backend.service;

import br.ufpb.iago.backend.dto.GuideSummaryResponseDTO;
import br.ufpb.iago.backend.model.PaymentStatus;
import br.ufpb.iago.backend.model.Status;
import br.ufpb.iago.backend.repository.AttractionSlotRepository;
import br.ufpb.iago.backend.repository.PaymentRepository;
import br.ufpb.iago.backend.repository.ReservationRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Service
public class GuideAnalyticsService {

    private final PaymentRepository paymentRepository;
    private final ReservationRepository reservationRepository;
    private final AttractionSlotRepository slotRepository;

    public GuideAnalyticsService(PaymentRepository paymentRepository,
                                 ReservationRepository reservationRepository,
                                 AttractionSlotRepository slotRepository) {
        this.paymentRepository = paymentRepository;
        this.reservationRepository = reservationRepository;
        this.slotRepository = slotRepository;
    }

    @Transactional(readOnly = true)
    public GuideSummaryResponseDTO getSummary(UUID guideId) {
        BigDecimal confirmedRevenue = safeAmount(paymentRepository.sumAmountByGuideIdAndStatus(guideId, PaymentStatus.APPROVED));
        BigDecimal pendingRevenue = safeAmount(reservationRepository.sumTotalAmountByGuideIdAndStatus(guideId, Status.PENDING_PAYMENT));
        BigDecimal refundedAmount = safeAmount(paymentRepository.sumAmountByGuideIdAndStatus(guideId, PaymentStatus.REFUNDED));

        long totalSlots = slotRepository.countByGuideId(guideId);
        long upcomingOpenSlots = slotRepository.countUpcomingOpenByGuideId(guideId, LocalDateTime.now());
        double averageOccupancyRate = computeOccupancyRate(slotRepository.sumOccupancyByGuideId(guideId));

        long totalReservations = reservationRepository.countByGuideId(guideId);
        long confirmedReservations = reservationRepository.countByGuideIdAndStatus(guideId, Status.CONFIRMED);
        long pendingPaymentReservations = reservationRepository.countByGuideIdAndStatus(guideId, Status.PENDING_PAYMENT);
        long cancelledReservations = reservationRepository.countByGuideIdAndStatus(guideId, Status.CANCELLED);
        long expiredReservations = reservationRepository.countByGuideIdAndStatus(guideId, Status.EXPIRED);

        return new GuideSummaryResponseDTO(
                confirmedRevenue,
                pendingRevenue,
                refundedAmount,
                totalSlots,
                upcomingOpenSlots,
                averageOccupancyRate,
                totalReservations,
                confirmedReservations,
                pendingPaymentReservations,
                cancelledReservations,
                expiredReservations
        );
    }

    private BigDecimal safeAmount(BigDecimal value) {
        return value != null ? value : BigDecimal.ZERO;
    }

    private double computeOccupancyRate(List<Object[]> rows) {
        if (rows == null || rows.isEmpty() || rows.get(0) == null) {
            return 0.0;
        }
        Object[] row = rows.get(0);
        long booked = row[0] instanceof Number n ? n.longValue() : 0L;
        long capacity = row[1] instanceof Number n ? n.longValue() : 0L;
        if (capacity <= 0) {
            return 0.0;
        }
        return BigDecimal.valueOf(booked * 100.0)
                .divide(BigDecimal.valueOf(capacity), 2, RoundingMode.HALF_UP)
                .doubleValue();
    }
}
