package br.ufpb.iago.backend.payment;

import br.ufpb.iago.backend.exception.BusinessException;
import br.ufpb.iago.backend.model.Payment;
import br.ufpb.iago.backend.model.PaymentProviderType;
import br.ufpb.iago.backend.model.PaymentStatus;
import br.ufpb.iago.backend.model.Reservation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

@Component
@ConditionalOnProperty(name = "titureco.payment.provider", havingValue = "mercadopago")
public class MercadoPagoPaymentProvider implements PaymentProvider {

    private static final Logger log = LoggerFactory.getLogger(MercadoPagoPaymentProvider.class);
    private static final long MAX_SIGNATURE_AGE_SECONDS = 300;

    private final RestClient restClient;
    private final String webhookSecret;
    private final String webhookUrl;
    private final String frontendUrl;
    private final boolean sandbox;

    public MercadoPagoPaymentProvider(
            @Value("${titureco.payment.mercadopago.base-url:https://api.mercadopago.com}") String baseUrl,
            @Value("${titureco.payment.mercadopago.access-token:}") String accessToken,
            @Value("${titureco.payment.mercadopago.webhook-secret:}") String webhookSecret,
            @Value("${titureco.payment.mercadopago.webhook-url:}") String webhookUrl,
            @Value("${titureco.frontend.url:http://localhost:5173}") String frontendUrl,
            @Value("${titureco.payment.mercadopago.sandbox:true}") boolean sandbox) {
        this.webhookSecret = webhookSecret;
        this.webhookUrl = webhookUrl;
        this.frontendUrl = frontendUrl;
        this.sandbox = sandbox;
        this.restClient = RestClient.builder()
                .baseUrl(baseUrl)
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                .defaultHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .build();
    }

    @Override
    public PaymentProviderType getProviderType() {
        return PaymentProviderType.MERCADO_PAGO;
    }

    @Override
    @SuppressWarnings("unchecked")
    public CheckoutSessionResult createCheckoutSession(Reservation reservation, Payment payment) {
        String returnBase = frontendUrl + "/reservations/" + reservation.getId() + "/payment-return";

        Map<String, Object> item = Map.of(
                "id", reservation.getAttraction().getId().toString(),
                "title", reservation.getAttraction().getTitle(),
                "quantity", reservation.getQuantity(),
                "unit_price", reservation.getUnitPrice(),
                "currency_id", "BRL"
        );

        Map<String, Object> body = new HashMap<>();
        body.put("items", List.of(item));
        body.put("external_reference", reservation.getId().toString());
        body.put("back_urls", Map.of(
                "success", returnBase + "?status=approved",
                "pending", returnBase + "?status=pending",
                "failure", returnBase + "?status=rejected"
        ));
        body.put("auto_return", "approved");

        if (reservation.getExpiresAt() != null) {
            body.put("expires", true);
            body.put("expiration_date_to",
                    reservation.getExpiresAt().atOffset(ZoneOffset.UTC).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME));
        }
        if (webhookUrl != null && !webhookUrl.isBlank()) {
            body.put("notification_url", webhookUrl);
        }

        Map<String, Object> response = restClient.post()
                .uri("/checkout/preferences")
                .header("X-Idempotency-Key", "pref-" + payment.getId())
                .body(body)
                .retrieve()
                .body(Map.class);

        if (response == null || response.get("id") == null) {
            throw new BusinessException("Não foi possível criar a sessão de pagamento no Mercado Pago");
        }

        String preferenceId = String.valueOf(response.get("id"));
        Object urlObj = sandbox ? response.get("sandbox_init_point") : response.get("init_point");
        if (urlObj == null) {
            urlObj = response.get("init_point");
        }
        String checkoutUrl = urlObj != null ? String.valueOf(urlObj) : null;
        return new CheckoutSessionResult(preferenceId, checkoutUrl);
    }

    @Override
    @SuppressWarnings("unchecked")
    public ExternalPaymentDetails fetchPayment(String providerPaymentId) {
        Map<String, Object> response = restClient.get()
                .uri("/v1/payments/{id}", providerPaymentId)
                .retrieve()
                .body(Map.class);

        if (response == null) {
            throw new BusinessException("Não foi possível consultar o pagamento no Mercado Pago");
        }

        String rawStatus = response.get("status") != null ? String.valueOf(response.get("status")) : "pending";
        String externalRef = response.get("external_reference") != null
                ? String.valueOf(response.get("external_reference"))
                : null;
        BigDecimal amount = response.get("transaction_amount") != null
                ? new BigDecimal(String.valueOf(response.get("transaction_amount")))
                : BigDecimal.ZERO;

        return new ExternalPaymentDetails(providerPaymentId, mapStatus(rawStatus), externalRef, amount);
    }

    @Override
    @SuppressWarnings("unchecked")
    public RefundResult refundPayment(String providerPaymentId, BigDecimal amount, String idempotencyKey) {
        Map<String, Object> body = amount != null ? Map.of("amount", amount) : Map.of();
        Map<String, Object> response = restClient.post()
                .uri("/v1/payments/{id}/refunds", providerPaymentId)
                .header("X-Idempotency-Key", idempotencyKey)
                .body(body)
                .retrieve()
                .body(Map.class);

        String refundId = response != null && response.get("id") != null
                ? String.valueOf(response.get("id"))
                : "mp-refund-" + idempotencyKey;
        return new RefundResult(refundId, true);
    }

    @Override
    public boolean verifyWebhookSignature(String xSignature, String xRequestId, String dataId) {
        return verifyHmacSignature(webhookSecret, xSignature, xRequestId, dataId);
    }

    public static boolean verifyHmacSignature(String secret, String xSignature, String xRequestId, String dataId) {
        if (secret == null || secret.isBlank() || xSignature == null || xSignature.isBlank() || dataId == null || dataId.isBlank()) {
            return false;
        }
        String ts = null;
        String v1 = null;
        for (String part : xSignature.split(",")) {
            String[] kv = part.trim().split("=", 2);
            if (kv.length == 2) {
                if ("ts".equals(kv[0].trim())) ts = kv[1].trim();
                if ("v1".equals(kv[0].trim())) v1 = kv[1].trim();
            }
        }
        if (ts == null || v1 == null) {
            return false;
        }

        try {
            long tsSeconds = Long.parseLong(ts);
            long nowSeconds = Instant.now().getEpochSecond();
            if (Math.abs(nowSeconds - tsSeconds) > MAX_SIGNATURE_AGE_SECONDS) {
                log.warn("Webhook Mercado Pago rejeitado por timestamp fora da janela ({}s)", Math.abs(nowSeconds - tsSeconds));
                return false;
            }
        } catch (NumberFormatException e) {
            return false;
        }

        StringBuilder manifest = new StringBuilder();
        manifest.append("id:").append(dataId).append(";");
        if (xRequestId != null && !xRequestId.isBlank()) {
            manifest.append("request-id:").append(xRequestId).append(";");
        }
        manifest.append("ts:").append(ts).append(";");

        String expected = computeHmacSha256Hex(secret, manifest.toString());
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                v1.toLowerCase().getBytes(StandardCharsets.UTF_8)
        );
    }

    public static String computeHmacSha256Hex(String secret, String message) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] raw = mac.doFinal(message.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(raw);
        } catch (Exception e) {
            throw new IllegalStateException("Falha ao calcular assinatura HMAC-SHA256", e);
        }
    }

    private PaymentStatus mapStatus(String raw) {
        return switch (raw.toLowerCase()) {
            case "approved" -> PaymentStatus.APPROVED;
            case "rejected" -> PaymentStatus.REJECTED;
            case "cancelled" -> PaymentStatus.CANCELLED;
            case "refunded", "charged_back" -> PaymentStatus.REFUNDED;
            default -> PaymentStatus.PENDING;
        };
    }
}
