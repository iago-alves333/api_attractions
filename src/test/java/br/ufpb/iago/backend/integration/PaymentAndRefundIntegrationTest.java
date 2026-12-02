package br.ufpb.iago.backend.integration;

import br.ufpb.iago.backend.dto.PaymentResponseDTO;
import br.ufpb.iago.backend.dto.ReservationRequestDTO;
import br.ufpb.iago.backend.dto.ReservationResponseDTO;
import br.ufpb.iago.backend.exception.InvalidCredentialsException;
import br.ufpb.iago.backend.mapper.ReservationMapperImpl;
import br.ufpb.iago.backend.model.Attraction;
import br.ufpb.iago.backend.model.AttractionSlot;
import br.ufpb.iago.backend.model.Payment;
import br.ufpb.iago.backend.model.PaymentStatus;
import br.ufpb.iago.backend.model.Reservation;
import br.ufpb.iago.backend.model.ReservationEvent;
import br.ufpb.iago.backend.model.Role;
import br.ufpb.iago.backend.model.SlotStatus;
import br.ufpb.iago.backend.model.Status;
import br.ufpb.iago.backend.model.User;
import br.ufpb.iago.backend.payment.MercadoPagoPaymentProvider;
import br.ufpb.iago.backend.payment.MockPaymentProvider;
import br.ufpb.iago.backend.repository.AttractionRepository;
import br.ufpb.iago.backend.repository.AttractionSlotRepository;
import br.ufpb.iago.backend.repository.IdempotencyKeyRepository;
import br.ufpb.iago.backend.repository.PaymentRepository;
import br.ufpb.iago.backend.repository.ReservationEventRepository;
import br.ufpb.iago.backend.repository.ReservationRepository;
import br.ufpb.iago.backend.repository.UserRepository;
import br.ufpb.iago.backend.repository.WebhookEventRepository;
import br.ufpb.iago.backend.service.AttractionSlotService;
import br.ufpb.iago.backend.service.IdempotencyService;
import br.ufpb.iago.backend.service.PaymentService;
import br.ufpb.iago.backend.service.ReservationAuditService;
import br.ufpb.iago.backend.service.ReservationExpirationJob;
import br.ufpb.iago.backend.service.ReservationService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import({
        ReservationService.class,
        AttractionSlotService.class,
        PaymentService.class,
        MockPaymentProvider.class,
        ReservationAuditService.class,
        IdempotencyService.class,
        ReservationExpirationJob.class,
        ReservationMapperImpl.class,
        PaymentAndRefundIntegrationTest.JacksonConfig.class
})
@TestPropertySource(properties = {
        "spring.flyway.enabled=true",
        "spring.jpa.hibernate.ddl-auto=validate",
        "titureco.payment.provider=mock",
        "titureco.payment.mercadopago.webhook-secret=test-mp-secret",
        "titureco.reservation.hold-minutes=15",
        "titureco.reservation.refund-window-hours=24"
})
@Testcontainers(disabledWithoutDocker = true)
class PaymentAndRefundIntegrationTest {

    private static final String WEBHOOK_SECRET = "test-mp-secret";

    static {
        if (System.getProperty("api.version") == null) {
            System.setProperty("api.version", "1.44");
        }
    }

    @TestConfiguration
    static class JacksonConfig {
        @Bean
        ObjectMapper objectMapper() {
            ObjectMapper mapper = new ObjectMapper();
            mapper.registerModule(new JavaTimeModule());
            return mapper;
        }
    }

    private static final DockerImageName POSTGIS_IMAGE = DockerImageName.parse("postgis/postgis:15-3.3")
            .asCompatibleSubstituteFor("postgres");

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgis = new PostgreSQLContainer<>(POSTGIS_IMAGE)
            .withDatabaseName("titureco_pay_test")
            .withUsername("test")
            .withPassword("test");

    @Autowired private ReservationService reservationService;
    @Autowired private AttractionSlotService slotService;
    @Autowired private PaymentService paymentService;
    @Autowired private ReservationExpirationJob expirationJob;
    @Autowired private MockPaymentProvider mockPaymentProvider;
    @Autowired private AttractionRepository attractionRepository;
    @Autowired private AttractionSlotRepository slotRepository;
    @Autowired private ReservationRepository reservationRepository;
    @Autowired private PaymentRepository paymentRepository;
    @Autowired private ReservationEventRepository eventRepository;
    @Autowired private WebhookEventRepository webhookEventRepository;
    @Autowired private IdempotencyKeyRepository idempotencyKeyRepository;
    @Autowired private UserRepository userRepository;

    private User guide;
    private User tourist;

    @BeforeEach
    void setUp() {
        webhookEventRepository.deleteAll();
        eventRepository.deleteAll();
        paymentRepository.deleteAll();
        idempotencyKeyRepository.deleteAll();
        reservationRepository.deleteAll();
        slotRepository.deleteAll();
        attractionRepository.deleteAll();
        userRepository.deleteAll();
        mockPaymentProvider.clearState();

        guide = createUser("Guia MP", "guia-mp@titureco.test", Role.GUIDE);
        tourist = createUser("Turista MP", "turista-mp@titureco.test", Role.TOURIST);
    }

    private User createUser(String name, String email, Role role) {
        User u = new User();
        u.setName(name);
        u.setEmail(email);
        u.setPassword("hashed");
        u.setRole(role);
        return userRepository.save(u);
    }

    private AttractionSlot createSlot(BigDecimal price, int capacity, LocalDateTime startAt) {
        Attraction a = new Attraction();
        a.setGuide(guide);
        a.setTitle("Catamarã " + UUID.randomUUID().toString().substring(0, 6));
        a.setDescription("Passeio guiado");
        a.setPrice(price);
        a.setAvailableSpots(capacity);
        Attraction saved = attractionRepository.save(a);

        AttractionSlot slot = new AttractionSlot();
        slot.setAttraction(saved);
        slot.setStartAt(startAt);
        slot.setEndAt(startAt.plusHours(2));
        slot.setCapacity(capacity);
        slot.setStatus(SlotStatus.OPEN);
        return slotRepository.save(slot);
    }

    private String signWebhook(String dataId, String requestId) {
        long ts = Instant.now().getEpochSecond();
        String manifest = "id:" + dataId + ";request-id:" + requestId + ";ts:" + ts + ";";
        String v1 = MercadoPagoPaymentProvider.computeHmacSha256Hex(WEBHOOK_SECRET, manifest);
        return "ts=" + ts + ",v1=" + v1;
    }

    @Test
    @DisplayName("Checkout + webhook válido deve confirmar reserva e deduplicar reenvio do mesmo webhook")
    void checkoutAndVerifiedWebhookConfirmsIdempotently() {
        AttractionSlot slot = createSlot(new BigDecimal("150.00"), 10, LocalDateTime.now().plusDays(3));
        ReservationResponseDTO res = reservationService.create(
                new ReservationRequestDTO(slot.getAttraction().getId(), null, slot.getId(), 2),
                tourist.getId(),
                "res-key-1"
        );

        PaymentResponseDTO checkout1 = paymentService.createOrReuseCheckout(res.id(), tourist.getId(), "chk-1");
        PaymentResponseDTO checkout2 = paymentService.createOrReuseCheckout(res.id(), tourist.getId(), "chk-2");
        assertThat(checkout2.id()).isEqualTo(checkout1.id());
        assertThat(checkout1.checkoutUrl()).contains(res.id().toString());

        String mpPaymentId = "mp-pay-1001";
        mockPaymentProvider.registerSimulatedPayment(mpPaymentId, PaymentStatus.APPROVED, res.id(), new BigDecimal("300.00"));
        String reqId = "req-1001";
        String sig = signWebhook(mpPaymentId, reqId);

        paymentService.processMercadoPagoWebhook(sig, reqId, mpPaymentId, "payment", "{\"data\":{\"id\":\"mp-pay-1001\"}}");
        paymentService.processMercadoPagoWebhook(sig, reqId, mpPaymentId, "payment", "{\"data\":{\"id\":\"mp-pay-1001\"}}");

        Reservation updated = reservationRepository.findById(res.id()).orElseThrow();
        assertThat(updated.getStatus()).isEqualTo(Status.CONFIRMED);
        assertThat(updated.getExpiresAt()).isNull();

        Payment payment = paymentRepository.findById(checkout1.id()).orElseThrow();
        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.APPROVED);
        assertThat(payment.getProviderPaymentId()).isEqualTo(mpPaymentId);

        List<ReservationEvent> events = eventRepository.findByReservationIdOrderByCreatedAtAsc(res.id());
        assertThat(events).extracting(ReservationEvent::getEventType)
                .containsExactly("HOLD_CREATED", "CHECKOUT_CREATED", "PAYMENT_APPROVED");
    }

    @Test
    @DisplayName("Webhook com assinatura inválida deve retornar 401 InvalidCredentialsException")
    void invalidSignatureRejected() {
        assertThatThrownBy(() -> paymentService.processMercadoPagoWebhook(
                "ts=1700000000,v1=deadbeef", "req-bad", "mp-pay-bad", "payment", "{}"))
                .isInstanceOf(InvalidCredentialsException.class);
    }

    @Test
    @DisplayName("Pagamento aprovado recebido após expiração do hold deve disparar reembolso automático")
    void latePaymentAfterExpirationTriggersAutoRefund() {
        AttractionSlot slot = createSlot(new BigDecimal("90.00"), 5, LocalDateTime.now().plusDays(3));
        ReservationResponseDTO res = reservationService.create(
                new ReservationRequestDTO(slot.getAttraction().getId(), null, slot.getId(), 1),
                tourist.getId(),
                null
        );
        paymentService.createOrReuseCheckout(res.id(), tourist.getId(), null);

        Reservation entity = reservationRepository.findById(res.id()).orElseThrow();
        entity.setExpiresAt(LocalDateTime.now().minusMinutes(5));
        reservationRepository.save(entity);
        assertThat(expirationJob.expirePendingHolds()).isEqualTo(1);

        String mpPaymentId = "mp-pay-late";
        mockPaymentProvider.registerSimulatedPayment(mpPaymentId, PaymentStatus.APPROVED, res.id(), new BigDecimal("90.00"));
        String reqId = "req-late";
        paymentService.processMercadoPagoWebhook(signWebhook(mpPaymentId, reqId), reqId, mpPaymentId, "payment", "{}");

        assertThat(reservationRepository.findById(res.id()).orElseThrow().getStatus()).isEqualTo(Status.EXPIRED);
        assertThat(mockPaymentProvider.getRecordedRefunds()).containsKey(mpPaymentId);

        List<ReservationEvent> events = eventRepository.findByReservationIdOrderByCreatedAtAsc(res.id());
        assertThat(events).extracting(ReservationEvent::getEventType)
                .contains("HOLD_EXPIRED", "LATE_PAYMENT_REFUNDED");
    }

    @Test
    @DisplayName("Cancelamento pelo turista com >=24h reembolsa automaticamente; com <24h não reembolsa")
    void cancellation24hRefundPolicy() {
        // Caso 1: >= 24h (72h antes) -> reembolso automático
        AttractionSlot farSlot = createSlot(new BigDecimal("100.00"), 5, LocalDateTime.now().plusHours(72));
        ReservationResponseDTO farRes = reservationService.create(
                new ReservationRequestDTO(farSlot.getAttraction().getId(), null, farSlot.getId(), 2),
                tourist.getId(),
                null
        );
        paymentService.createOrReuseCheckout(farRes.id(), tourist.getId(), null);
        mockPaymentProvider.registerSimulatedPayment("mp-far", PaymentStatus.APPROVED, farRes.id(), new BigDecimal("200.00"));
        paymentService.processMercadoPagoWebhook(signWebhook("mp-far", "r-far"), "r-far", "mp-far", "payment", "{}");

        reservationService.cancel(farRes.id(), tourist.getId());

        assertThat(slotRepository.findById(farSlot.getId()).orElseThrow().getBookedSpots()).isZero();
        assertThat(mockPaymentProvider.getRecordedRefunds()).containsKey("mp-far");
        assertThat(eventRepository.findByReservationIdOrderByCreatedAtAsc(farRes.id()))
                .extracting(ReservationEvent::getEventType)
                .contains("REFUND_EXECUTED", "CANCELLED_WITH_REFUND");

        // Caso 2: < 24h (6h antes) -> libera vagas sem reembolso automático
        AttractionSlot nearSlot = createSlot(new BigDecimal("100.00"), 5, LocalDateTime.now().plusHours(6));
        ReservationResponseDTO nearRes = reservationService.create(
                new ReservationRequestDTO(nearSlot.getAttraction().getId(), null, nearSlot.getId(), 1),
                tourist.getId(),
                null
        );
        paymentService.createOrReuseCheckout(nearRes.id(), tourist.getId(), null);
        mockPaymentProvider.registerSimulatedPayment("mp-near", PaymentStatus.APPROVED, nearRes.id(), new BigDecimal("100.00"));
        paymentService.processMercadoPagoWebhook(signWebhook("mp-near", "r-near"), "r-near", "mp-near", "payment", "{}");

        reservationService.cancel(nearRes.id(), tourist.getId());

        assertThat(slotRepository.findById(nearSlot.getId()).orElseThrow().getBookedSpots()).isZero();
        assertThat(mockPaymentProvider.getRecordedRefunds()).doesNotContainKey("mp-near");
        assertThat(eventRepository.findByReservationIdOrderByCreatedAtAsc(nearRes.id()))
                .extracting(ReservationEvent::getEventType)
                .contains("CANCELLED_NO_REFUND");
    }

    @Test
    @DisplayName("Cancelamento de slot pelo guia deve reembolsar em lote todas as reservas confirmadas")
    void guideCancellingSlotRefundsConfirmedReservations() {
        AttractionSlot slot = createSlot(new BigDecimal("120.00"), 8, LocalDateTime.now().plusHours(10));
        ReservationResponseDTO res = reservationService.create(
                new ReservationRequestDTO(slot.getAttraction().getId(), null, slot.getId(), 2),
                tourist.getId(),
                null
        );
        paymentService.createOrReuseCheckout(res.id(), tourist.getId(), null);
        mockPaymentProvider.registerSimulatedPayment("mp-bulk", PaymentStatus.APPROVED, res.id(), new BigDecimal("240.00"));
        paymentService.processMercadoPagoWebhook(signWebhook("mp-bulk", "r-bulk"), "r-bulk", "mp-bulk", "payment", "{}");

        slotService.cancel(slot.getAttraction().getId(), slot.getId(), guide.getId(), false);

        AttractionSlot reloadedSlot = slotRepository.findById(slot.getId()).orElseThrow();
        assertThat(reloadedSlot.getStatus()).isEqualTo(SlotStatus.CANCELLED);
        assertThat(reloadedSlot.getBookedSpots()).isZero();
        assertThat(reservationRepository.findById(res.id()).orElseThrow().getStatus()).isEqualTo(Status.CANCELLED);
        assertThat(mockPaymentProvider.getRecordedRefunds()).containsKey("mp-bulk");
        assertThat(eventRepository.findByReservationIdOrderByCreatedAtAsc(res.id()))
                .extracting(ReservationEvent::getEventType)
                .contains("REFUND_EXECUTED", "CANCELLED_BY_GUIDE_SLOT");
    }
}
