package br.ufpb.iago.backend.payment;

import br.ufpb.iago.backend.model.Payment;
import br.ufpb.iago.backend.model.PaymentProviderType;
import br.ufpb.iago.backend.model.PaymentStatus;
import br.ufpb.iago.backend.model.Reservation;

import java.math.BigDecimal;

public interface PaymentProvider {

    PaymentProviderType getProviderType();

    CheckoutSessionResult createCheckoutSession(Reservation reservation, Payment payment);

    ExternalPaymentDetails fetchPayment(String providerPaymentId);

    RefundResult refundPayment(String providerPaymentId, BigDecimal amount, String idempotencyKey);

    boolean verifyWebhookSignature(String xSignature, String xRequestId, String dataId);

    record CheckoutSessionResult(String preferenceId, String checkoutUrl) {}

    record ExternalPaymentDetails(
            String providerPaymentId,
            PaymentStatus status,
            String externalReference,
            BigDecimal amount
    ) {}

    record RefundResult(String refundId, boolean refunded) {}
}
