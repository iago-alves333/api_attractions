package br.ufpb.iago.backend.controller;

import br.ufpb.iago.backend.dto.ReservationResponseDTO;
import br.ufpb.iago.backend.service.PaymentService;
import br.ufpb.iago.backend.service.ReservationService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/webhooks")
public class WebhookController {

    private final ReservationService reservationService;
    private final PaymentService paymentService;
    private final ObjectMapper objectMapper;

    public WebhookController(ReservationService reservationService,
                             PaymentService paymentService,
                             ObjectMapper objectMapper) {
        this.reservationService = reservationService;
        this.paymentService = paymentService;
        this.objectMapper = objectMapper;
    }

    /**
     * POST /api/v1/webhooks/reservations/{id}/confirm
     * Endpoint M2M para confirmação automática de reserva (ex.: callback interno).
     * A autenticação HMAC-SHA256 é aplicada na borda pelo API Gateway em rede interna.
     */
    @PostMapping("/reservations/{id}/confirm")
    public ResponseEntity<ReservationResponseDTO> confirmReservation(@PathVariable UUID id) {
        return ResponseEntity.ok(reservationService.confirm(id, null, true));
    }

    /**
     * POST /api/v1/webhooks/mercadopago
     * Recebe notificações de pagamento do Mercado Pago (Checkout Pro),
     * valida assinatura HMAC-SHA256 (x-signature) e consulta o status autoritativo na API do MP.
     */
    @PostMapping("/mercadopago")
    public ResponseEntity<Map<String, String>> handleMercadoPagoWebhook(
            @RequestHeader(value = "x-signature", required = false) String xSignature,
            @RequestHeader(value = "x-request-id", required = false) String xRequestId,
            @RequestParam(value = "data.id", required = false) String queryDataId,
            @RequestParam(value = "type", required = false) String queryType,
            @RequestBody(required = false) String rawBody) {

        String dataId = queryDataId;
        String topic = queryType;

        if ((dataId == null || dataId.isBlank()) && rawBody != null && !rawBody.isBlank()) {
            try {
                JsonNode root = objectMapper.readTree(rawBody);
                if (root.has("data") && root.get("data").has("id")) {
                    dataId = root.get("data").get("id").asText();
                }
                if ((topic == null || topic.isBlank()) && root.has("type")) {
                    topic = root.get("type").asText();
                }
            } catch (Exception ignored) {
                // rawBody inválido será rejeitado pela validação de assinatura / dataId
            }
        }

        paymentService.processMercadoPagoWebhook(
                xSignature,
                xRequestId,
                dataId,
                topic != null ? topic : "payment",
                rawBody != null ? rawBody : "{}"
        );

        return ResponseEntity.ok(Map.of("status", "received"));
    }
}
