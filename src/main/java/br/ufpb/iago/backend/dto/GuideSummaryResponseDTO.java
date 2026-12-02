package br.ufpb.iago.backend.dto;

import java.math.BigDecimal;

public record GuideSummaryResponseDTO(
        BigDecimal confirmedRevenue,
        BigDecimal pendingRevenue,
        BigDecimal refundedAmount,
        long totalSlots,
        long upcomingOpenSlots,
        double averageOccupancyRate,
        long totalReservations,
        long confirmedReservations,
        long pendingPaymentReservations,
        long cancelledReservations,
        long expiredReservations
) {}
