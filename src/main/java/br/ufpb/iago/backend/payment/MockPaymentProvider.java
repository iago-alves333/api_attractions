package br.ufpb.iago.backend.payment;

import br.ufpb.iago.backend.model.Payment;
import br.ufpb.iago.backend.model.PaymentProviderType;
import br.ufpb.iago.backend.model.PaymentStatus;
import br.ufpb.iago.backend.model.Reservation;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Component
@ConditionalOnProperty(name = "titureco.payment.provider", havingValue = "mock", matchIfMissing = true)
public class MockPaymentProvider implements PaymentProvider {

    private final String frontendUrl;
    private final String webhookSecret;
    private final Map<String, ExternalPaymentDetails> simulatedPayments = new ConcurrentHashMap<>();
    private final Map<String, BigDecimal> recordedRefunds = new ConcurrentHashMap<>();

    public MockPaymentProvider(
            @Value("${titureco.frontend.url:http://localhost:5173}") String frontendUrl,
            @Value("${titureco.payment.mercadopago.webhook-secret:mock-webhook-secret}") String webhookSecret) {
        this.frontendUrl = frontendUrl;
        this.webhookSecret = webhookSecret;
    }

    public void registerSimulatedPayment(String providerPaymentId,
                                         PaymentStatus status,
                                         UUID reservationId,
                                         BigDecimal amount) {
        simulatedPayments.put(providerPaymentId, new ExternalPaymentDetails(
                providerPaymentId, status, reservationId.toString(), amount
        ));
    }

    public Map<String, BigDecimal> getRecordedRefunds() {
        return recordedRefunds;
    }

    public void clearState() {
        simulatedPayments.clear();
        recordedRefunds.clear();
    }

    @Override
    public PaymentProviderType getProviderType() {
        return PaymentProviderType.MOCK;
    }

    @Override
    public CheckoutSessionResult createCheckoutSession(Reservation reservation, Payment payment) {
        String prefId = "mock_pref_" + UUID.randomUUID();
        String url = frontendUrl + "/reservations/" + reservation.getId()
                + "/payment-return?mockPreferenceId=" + prefId;
        return new CheckoutSessionResult(prefId, url);
    }

    @Override
    public ExternalPaymentDetails fetchPayment(String providerPaymentId) {
        ExternalPaymentDetails existing = simulatedPayments.get(providerPaymentId);
        if (existing != null) {
            return existing;
        }
        return new ExternalPaymentDetails(providerPaymentId, PaymentStatus.APPROVED, null, BigDecimal.ZERO);
    }

    @Override
    public RefundResult refundPayment(String providerPaymentId, BigDecimal amount, String idempotencyKey) {
        recordedRefunds.put(providerPaymentId, amount != null ? amount : BigDecimal.ZERO);
        return new RefundResult("mock_refund_" + idempotencyKey, true);
    }

    @Override
    public boolean verifyWebhookSignature(String xSignature, String xRequestId, String dataId) {
        return MercadoPagoPaymentProvider.verifyHmacSignature(webhookSecret, xSignature, xRequestId, dataId);
    }
}
