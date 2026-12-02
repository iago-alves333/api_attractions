package br.ufpb.iago.backend.service;

import br.ufpb.iago.backend.dto.PaymentResponseDTO;
import br.ufpb.iago.backend.exception.BusinessException;
import br.ufpb.iago.backend.exception.InvalidCredentialsException;
import br.ufpb.iago.backend.exception.InvalidReservationStateException;
import br.ufpb.iago.backend.exception.ReservationNotFoundException;
import br.ufpb.iago.backend.metrics.ProMetrics;
import br.ufpb.iago.backend.model.ActorType;
import br.ufpb.iago.backend.model.Payment;
import br.ufpb.iago.backend.model.PaymentStatus;
import br.ufpb.iago.backend.model.Reservation;
import br.ufpb.iago.backend.model.Status;
import br.ufpb.iago.backend.model.WebhookEvent;
import br.ufpb.iago.backend.model.WebhookEventStatus;
import br.ufpb.iago.backend.payment.PaymentProvider;
import br.ufpb.iago.backend.repository.PaymentRepository;
import br.ufpb.iago.backend.repository.ReservationRepository;
import br.ufpb.iago.backend.repository.WebhookEventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
public class PaymentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);
    private static final String CHECKOUT_ENDPOINT_PREFIX = "POST /api/v1/reservations/";

    private final PaymentRepository paymentRepository;
    private final ReservationRepository reservationRepository;
    private final WebhookEventRepository webhookEventRepository;
    private final PaymentProvider paymentProvider;
    private final ReservationAuditService auditService;
    private final IdempotencyService idempotencyService;
    private ProMetrics proMetrics;

    public PaymentService(PaymentRepository paymentRepository,
                          ReservationRepository reservationRepository,
                          WebhookEventRepository webhookEventRepository,
                          PaymentProvider paymentProvider,
                          ReservationAuditService auditService,
                          IdempotencyService idempotencyService) {
        this.paymentRepository = paymentRepository;
        this.reservationRepository = reservationRepository;
        this.webhookEventRepository = webhookEventRepository;
        this.paymentProvider = paymentProvider;
        this.auditService = auditService;
        this.idempotencyService = idempotencyService;
    }

    @Autowired(required = false)
    public void setProMetrics(ProMetrics proMetrics) {
        this.proMetrics = proMetrics;
    }

    @Transactional
    public PaymentResponseDTO createOrReuseCheckout(UUID reservationId, UUID touristId, String idempotencyKey) {
        if (idempotencyService != null && idempotencyKey != null && !idempotencyKey.isBlank()) {
            return idempotencyService.execute(
                    idempotencyKey,
                    touristId,
                    CHECKOUT_ENDPOINT_PREFIX + reservationId + "/checkout",
                    Map.of("reservationId", reservationId.toString()),
                    HttpStatus.CREATED.value(),
                    PaymentResponseDTO.class,
                    () -> createOrReuseCheckoutInternal(reservationId, touristId)
            );
        }
        return createOrReuseCheckoutInternal(reservationId, touristId);
    }

    private PaymentResponseDTO createOrReuseCheckoutInternal(UUID reservationId, UUID touristId) {
        Reservation reservation = reservationRepository.findByIdWithLock(reservationId)
                .orElseThrow(ReservationNotFoundException::new);

        if (!reservation.getTourist().getId().equals(touristId)) {
            throw new AccessDeniedException("Você não tem permissão para pagar esta reserva");
        }
        if (reservation.getStatus() != Status.PENDING_PAYMENT) {
            throw new InvalidReservationStateException("Apenas reservas aguardando pagamento podem iniciar checkout");
        }
        if (reservation.getExpiresAt() != null && !reservation.getExpiresAt().isAfter(LocalDateTime.now())) {
            throw new InvalidReservationStateException("O prazo de pagamento desta reserva expirou");
        }
        if (reservation.getTotalAmount() == null || reservation.getTotalAmount().compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException("Reservas gratuitas não requerem checkout de pagamento");
        }

        // Reutiliza sessão de checkout ativa já gerada para esta reserva
        List<Payment> openPayments = paymentRepository.findByReservationIdAndStatusIn(
                reservationId, List.of(PaymentStatus.CREATED, PaymentStatus.PENDING)
        );
        for (Payment existing : openPayments) {
            if (existing.getCheckoutUrl() != null && !existing.getCheckoutUrl().isBlank()) {
                return PaymentResponseDTO.from(existing);
            }
        }

        Payment payment = new Payment();
        payment.setReservation(reservation);
        payment.setProvider(paymentProvider.getProviderType());
        payment.setStatus(PaymentStatus.CREATED);
        payment.setAmount(reservation.getTotalAmount());
        payment.setCurrency("BRL");
        payment = paymentRepository.save(payment);

        PaymentProvider.CheckoutSessionResult session = paymentProvider.createCheckoutSession(reservation, payment);
        payment.setProviderPreferenceId(session.preferenceId());
        payment.setCheckoutUrl(session.checkoutUrl());
        payment = paymentRepository.save(payment);

        auditService.record(
                reservation,
                "CHECKOUT_CREATED",
                Status.PENDING_PAYMENT,
                Status.PENDING_PAYMENT,
                ActorType.TOURIST,
                touristId,
                "Sessão de checkout criada",
                Map.of("paymentId", payment.getId().toString(), "provider", payment.getProvider().name())
        );

        return PaymentResponseDTO.from(payment);
    }

    @Transactional(readOnly = true)
    public List<PaymentResponseDTO> findByReservation(UUID reservationId, UUID userId, boolean isAdmin) {
        Reservation reservation = reservationRepository.findById(reservationId)
                .orElseThrow(ReservationNotFoundException::new);

        boolean isTourist = reservation.getTourist() != null && reservation.getTourist().getId().equals(userId);
        boolean isGuide = reservation.getAttraction() != null
                && reservation.getAttraction().getGuide() != null
                && reservation.getAttraction().getGuide().getId().equals(userId);

        if (!isAdmin && !isTourist && !isGuide) {
            throw new AccessDeniedException("Você não tem permissão para ver os pagamentos desta reserva");
        }

        return paymentRepository.findByReservationIdOrderByCreatedAtDesc(reservationId).stream()
                .map(PaymentResponseDTO::from)
                .toList();
    }

    @Transactional
    public void processMercadoPagoWebhook(String xSignature,
                                          String xRequestId,
                                          String dataId,
                                          String topic,
                                          String rawPayload) {
        if (!paymentProvider.verifyWebhookSignature(xSignature, xRequestId, dataId)) {
            if (proMetrics != null) proMetrics.recordWebhookProcessed("invalid_signature");
            throw new InvalidCredentialsException("Assinatura de webhook inválida");
        }

        String providerName = paymentProvider.getProviderType().name();
        PaymentProvider.ExternalPaymentDetails details = paymentProvider.fetchPayment(dataId);

        String eventKey = (xRequestId != null && !xRequestId.isBlank())
                ? dataId + ":" + details.status().name() + ":" + xRequestId
                : dataId + ":" + details.status().name();

        if (webhookEventRepository.existsByProviderAndProviderEventId(providerName, eventKey)) {
            log.info("Webhook duplicado ignorado ({} / {})", providerName, eventKey);
            if (proMetrics != null) proMetrics.recordWebhookProcessed("duplicate");
            return;
        }

        WebhookEvent eventLog = new WebhookEvent();
        eventLog.setProvider(providerName);
        eventLog.setProviderEventId(eventKey);
        eventLog.setTopic(topic);
        eventLog.setResourceId(dataId);
        eventLog.setPayload(rawPayload);

        if (details.externalReference() == null || details.externalReference().isBlank()) {
            eventLog.setStatus(WebhookEventStatus.IGNORED);
            webhookEventRepository.save(eventLog);
            if (proMetrics != null) proMetrics.recordWebhookProcessed("ignored");
            return;
        }

        UUID reservationId;
        try {
            reservationId = UUID.fromString(details.externalReference());
        } catch (IllegalArgumentException e) {
            eventLog.setStatus(WebhookEventStatus.IGNORED);
            webhookEventRepository.save(eventLog);
            if (proMetrics != null) proMetrics.recordWebhookProcessed("ignored");
            return;
        }

        Optional<Reservation> resOpt = reservationRepository.findByIdWithLock(reservationId);
        if (resOpt.isEmpty()) {
            eventLog.setStatus(WebhookEventStatus.IGNORED);
            webhookEventRepository.save(eventLog);
            if (proMetrics != null) proMetrics.recordWebhookProcessed("ignored");
            return;
        }

        Reservation reservation = resOpt.get();
        Payment payment = resolvePaymentForWebhook(reservation, details);

        switch (details.status()) {
            case APPROVED -> handleApprovedPayment(reservation, payment, details);
            case REJECTED, CANCELLED -> handleRejectedPayment(reservation, payment, details);
            case REFUNDED -> {
                payment.setStatus(PaymentStatus.REFUNDED);
                if (payment.getRefundedAt() == null) payment.setRefundedAt(LocalDateTime.now());
                paymentRepository.save(payment);
            }
            default -> {
                payment.setStatus(PaymentStatus.PENDING);
                paymentRepository.save(payment);
            }
        }

        eventLog.setStatus(WebhookEventStatus.PROCESSED);
        webhookEventRepository.save(eventLog);
        if (proMetrics != null) proMetrics.recordWebhookProcessed("processed");
    }

    @Transactional
    public boolean refundConfirmedReservation(Reservation reservation,
                                              ActorType actorType,
                                              UUID actorId,
                                              String reason) {
        Optional<Payment> approvedOpt = paymentRepository
                .findTopByReservationIdAndStatusOrderByCreatedAtDesc(reservation.getId(), PaymentStatus.APPROVED);

        if (approvedOpt.isEmpty()) {
            return false;
        }

        Payment payment = approvedOpt.get();
        if (payment.getProviderPaymentId() == null || payment.getProviderPaymentId().isBlank()) {
            return false;
        }

        PaymentProvider.RefundResult refund = paymentProvider.refundPayment(
                payment.getProviderPaymentId(),
                payment.getAmount(),
                "refund-" + reservation.getId()
        );

        payment.setStatus(PaymentStatus.REFUNDED);
        payment.setRefundId(refund.refundId());
        payment.setRefundedAt(LocalDateTime.now());
        paymentRepository.save(payment);

        if (proMetrics != null) proMetrics.recordRefundExecuted(actorType);

        auditService.record(
                reservation,
                "REFUND_EXECUTED",
                reservation.getStatus(),
                reservation.getStatus(),
                actorType,
                actorId,
                reason,
                Map.of(
                        "paymentId", payment.getId().toString(),
                        "refundId", refund.refundId(),
                        "amount", payment.getAmount().toPlainString()
                )
        );
        return true;
    }

    @Transactional
    public void cancelOpenPayments(UUID reservationId, PaymentStatus targetStatus) {
        List<Payment> openPayments = paymentRepository.findByReservationIdAndStatusIn(
                reservationId, List.of(PaymentStatus.CREATED, PaymentStatus.PENDING)
        );
        for (Payment p : openPayments) {
            p.setStatus(targetStatus);
            paymentRepository.save(p);
        }
    }

    private Payment resolvePaymentForWebhook(Reservation reservation,
                                             PaymentProvider.ExternalPaymentDetails details) {
        Optional<Payment> byProviderId = paymentRepository.findByProviderPaymentId(details.providerPaymentId());
        if (byProviderId.isPresent()) {
            return byProviderId.get();
        }
        Optional<Payment> latest = paymentRepository.findTopByReservationIdOrderByCreatedAtDesc(reservation.getId());
        if (latest.isPresent() && latest.get().getProviderPaymentId() == null) {
            Payment p = latest.get();
            p.setProviderPaymentId(details.providerPaymentId());
            return p;
        }
        Payment p = new Payment();
        p.setReservation(reservation);
        p.setProvider(paymentProvider.getProviderType());
        p.setProviderPaymentId(details.providerPaymentId());
        p.setAmount(details.amount().compareTo(BigDecimal.ZERO) > 0 ? details.amount() : reservation.getTotalAmount());
        p.setCurrency("BRL");
        p.setStatus(PaymentStatus.PENDING);
        return p;
    }

    private void handleApprovedPayment(Reservation reservation,
                                       Payment payment,
                                       PaymentProvider.ExternalPaymentDetails details) {
        Status current = reservation.getStatus();
        if (current == Status.CONFIRMED || current == Status.COMPLETED) {
            // Já confirmada — garante status do pagamento sem duplicar evento
            if (payment.getStatus() != PaymentStatus.APPROVED) {
                payment.setStatus(PaymentStatus.APPROVED);
                payment.setPaidAt(LocalDateTime.now());
                paymentRepository.save(payment);
            }
            return;
        }

        if (current == Status.EXPIRED || current == Status.CANCELLED) {
            // Pagamento tardio após expiração ou cancelamento -> auto-reembolso
            PaymentProvider.RefundResult refund = paymentProvider.refundPayment(
                    details.providerPaymentId(),
                    payment.getAmount(),
                    "late-refund-" + reservation.getId()
            );
            payment.setStatus(PaymentStatus.REFUNDED);
            payment.setRefundId(refund.refundId());
            payment.setRefundedAt(LocalDateTime.now());
            paymentRepository.save(payment);

            if (proMetrics != null) proMetrics.recordLatePaymentRefunded();

            auditService.record(
                    reservation,
                    "LATE_PAYMENT_REFUNDED",
                    current,
                    current,
                    ActorType.WEBHOOK,
                    null,
                    "Pagamento recebido após expiração ou cancelamento; reembolso automático executado",
                    Map.of("providerPaymentId", details.providerPaymentId(), "refundId", refund.refundId())
            );
            return;
        }

        // Reserva em PENDING_PAYMENT ou PENDING -> confirma!
        payment.setStatus(PaymentStatus.APPROVED);
        payment.setPaidAt(LocalDateTime.now());
        paymentRepository.save(payment);

        reservation.setStatus(Status.CONFIRMED);
        reservation.setExpiresAt(null);
        reservationRepository.save(reservation);

        auditService.record(
                reservation,
                "PAYMENT_APPROVED",
                current,
                Status.CONFIRMED,
                ActorType.WEBHOOK,
                null,
                "Pagamento aprovado via webhook",
                Map.of("providerPaymentId", details.providerPaymentId(), "amount", payment.getAmount().toPlainString())
        );
    }

    private void handleRejectedPayment(Reservation reservation,
                                       Payment payment,
                                       PaymentProvider.ExternalPaymentDetails details) {
        payment.setStatus(details.status());
        paymentRepository.save(payment);

        auditService.record(
                reservation,
                "PAYMENT_REJECTED",
                reservation.getStatus(),
                reservation.getStatus(),
                ActorType.WEBHOOK,
                null,
                "Pagamento rejeitado ou cancelado no provedor",
                Map.of("providerPaymentId", details.providerPaymentId(), "paymentStatus", details.status().name())
        );
    }
}
