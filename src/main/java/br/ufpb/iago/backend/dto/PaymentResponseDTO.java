package br.ufpb.iago.backend.dto;

import br.ufpb.iago.backend.model.Payment;
import br.ufpb.iago.backend.model.PaymentProviderType;
import br.ufpb.iago.backend.model.PaymentStatus;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

public record PaymentResponseDTO(
        UUID id,
        UUID reservationId,
        PaymentProviderType provider,
        String providerPreferenceId,
        String providerPaymentId,
        PaymentStatus status,
        BigDecimal amount,
        String currency,
        String checkoutUrl,
        String refundId,
        LocalDateTime paidAt,
        LocalDateTime refundedAt,
        LocalDateTime expiresAt,
        LocalDateTime createdAt
) implements Serializable {
    public static PaymentResponseDTO from(Payment payment) {
        return new PaymentResponseDTO(
                payment.getId(),
                payment.getReservation().getId(),
                payment.getProvider(),
                payment.getProviderPreferenceId(),
                payment.getProviderPaymentId(),
                payment.getStatus(),
                payment.getAmount(),
                payment.getCurrency(),
                payment.getCheckoutUrl(),
                payment.getRefundId(),
                payment.getPaidAt(),
                payment.getRefundedAt(),
                payment.getReservation().getExpiresAt(),
                payment.getCreatedAt()
        );
    }
}
