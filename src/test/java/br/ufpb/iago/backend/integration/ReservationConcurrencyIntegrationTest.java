package br.ufpb.iago.backend.integration;

import br.ufpb.iago.backend.dto.ReservationRequestDTO;
import br.ufpb.iago.backend.dto.ReservationResponseDTO;
import br.ufpb.iago.backend.exception.BusinessException;
import br.ufpb.iago.backend.exception.NoAvailableSpotsException;
import br.ufpb.iago.backend.mapper.ReservationMapperImpl;
import br.ufpb.iago.backend.model.Attraction;
import br.ufpb.iago.backend.model.AttractionSlot;
import br.ufpb.iago.backend.model.Reservation;
import br.ufpb.iago.backend.model.ReservationEvent;
import br.ufpb.iago.backend.model.Role;
import br.ufpb.iago.backend.model.SlotStatus;
import br.ufpb.iago.backend.model.Status;
import br.ufpb.iago.backend.model.User;
import br.ufpb.iago.backend.repository.AttractionRepository;
import br.ufpb.iago.backend.repository.AttractionSlotRepository;
import br.ufpb.iago.backend.repository.IdempotencyKeyRepository;
import br.ufpb.iago.backend.repository.ReservationEventRepository;
import br.ufpb.iago.backend.repository.ReservationRepository;
import br.ufpb.iago.backend.repository.UserRepository;
import br.ufpb.iago.backend.service.IdempotencyService;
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
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import({
        ReservationService.class,
        ReservationAuditService.class,
        IdempotencyService.class,
        ReservationExpirationJob.class,
        br.ufpb.iago.backend.service.PaymentService.class,
        br.ufpb.iago.backend.payment.MockPaymentProvider.class,
        ReservationMapperImpl.class,
        ReservationConcurrencyIntegrationTest.JacksonConfig.class
})
@TestPropertySource(properties = {
        "spring.flyway.enabled=true",
        "spring.jpa.hibernate.ddl-auto=validate",
        "titureco.reservation.hold-minutes=15"
})
@Testcontainers(disabledWithoutDocker = true)
class ReservationConcurrencyIntegrationTest {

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
            .withDatabaseName("titureco_pro_test")
            .withUsername("test")
            .withPassword("test");

    @Autowired private ReservationService reservationService;
    @Autowired private ReservationExpirationJob expirationJob;
    @Autowired private AttractionRepository attractionRepository;
    @Autowired private AttractionSlotRepository slotRepository;
    @Autowired private ReservationRepository reservationRepository;
    @Autowired private ReservationEventRepository eventRepository;
    @Autowired private IdempotencyKeyRepository idempotencyKeyRepository;
    @Autowired private UserRepository userRepository;

    private User guide;

    @BeforeEach
    void cleanDatabase() {
        eventRepository.deleteAll();
        idempotencyKeyRepository.deleteAll();
        reservationRepository.deleteAll();
        slotRepository.deleteAll();
        attractionRepository.deleteAll();
        userRepository.deleteAll();

        guide = createUser("Guia Pro", "guia@titureco.test", Role.GUIDE);
    }

    private User createUser(String name, String email, Role role) {
        User u = new User();
        u.setName(name);
        u.setEmail(email);
        u.setPassword("hashed-pass");
        u.setRole(role);
        return userRepository.save(u);
    }

    private AttractionSlot createSlot(BigDecimal price, int capacity, LocalDateTime startAt) {
        Attraction a = new Attraction();
        a.setGuide(guide);
        a.setTitle("Passeio Teste " + UUID.randomUUID().toString().substring(0, 6));
        a.setDescription("Descrição");
        a.setPrice(price);
        a.setAvailableSpots(capacity);
        Attraction savedAttraction = attractionRepository.save(a);

        AttractionSlot slot = new AttractionSlot();
        slot.setAttraction(savedAttraction);
        slot.setStartAt(startAt);
        slot.setEndAt(startAt.plusHours(2));
        slot.setCapacity(capacity);
        slot.setStatus(SlotStatus.OPEN);
        return slotRepository.save(slot);
    }

    @Test
    @DisplayName("30 threads concorrentes em slot com capacidade 5 devem aprovar exatamente 5 reservas e zero overselling")
    void concurrentBookingsPreventOverselling() throws Exception {
        int threads = 30;
        int capacity = 5;
        AttractionSlot slot = createSlot(new BigDecimal("120.00"), capacity, LocalDateTime.now().plusDays(3));

        List<User> tourists = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            tourists.add(createUser("Turista " + i, "t" + i + "@titureco.test", Role.TOURIST));
        }

        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger succeeded = new AtomicInteger();
        AtomicInteger rejectedNoSpots = new AtomicInteger();
        List<Future<?>> futures = new ArrayList<>();

        for (int i = 0; i < threads; i++) {
            final UUID touristId = tourists.get(i).getId();
            futures.add(pool.submit(() -> {
                ready.countDown();
                try {
                    start.await();
                    ReservationRequestDTO req = new ReservationRequestDTO(
                            slot.getAttraction().getId(),
                            null,
                            slot.getId(),
                            1
                    );
                    ReservationResponseDTO res = reservationService.create(req, touristId, "key-" + touristId);
                    assertThat(res.status()).isEqualTo(Status.PENDING_PAYMENT);
                    assertThat(res.totalAmount()).isEqualByComparingTo("120.00");
                    succeeded.incrementAndGet();
                } catch (NoAvailableSpotsException e) {
                    rejectedNoSpots.incrementAndGet();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }));
        }

        ready.await();
        start.countDown();
        for (Future<?> f : futures) {
            f.get();
        }
        pool.shutdown();

        AttractionSlot reloaded = slotRepository.findById(slot.getId()).orElseThrow();
        assertThat(succeeded.get()).isEqualTo(capacity);
        assertThat(rejectedNoSpots.get()).isEqualTo(threads - capacity);
        assertThat(reloaded.getBookedSpots()).isEqualTo(capacity);
        assertThat(reloaded.getRemainingSpots()).isZero();
        assertThat(eventRepository.findAll()).hasSize(capacity);
    }

    @Test
    @DisplayName("Idempotency-Key repetida deve retornar a mesma reserva sem duplicar vagas e rejeitar payload divergente")
    void idempotencyPreventsDuplicateBooking() {
        User tourist = createUser("Maria", "maria@titureco.test", Role.TOURIST);
        AttractionSlot slot = createSlot(new BigDecimal("80.00"), 10, LocalDateTime.now().plusDays(2));

        ReservationRequestDTO req = new ReservationRequestDTO(slot.getAttraction().getId(), null, slot.getId(), 2);
        String key = "idem-" + UUID.randomUUID();

        ReservationResponseDTO first = reservationService.create(req, tourist.getId(), key);
        ReservationResponseDTO second = reservationService.create(req, tourist.getId(), key);

        assertThat(second.id()).isEqualTo(first.id());
        assertThat(slotRepository.findById(slot.getId()).orElseThrow().getBookedSpots()).isEqualTo(2);

        ReservationRequestDTO differentPayload = new ReservationRequestDTO(slot.getAttraction().getId(), null, slot.getId(), 3);
        assertThatThrownBy(() -> reservationService.create(differentPayload, tourist.getId(), key))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("Idempotency-Key");
    }

    @Test
    @DisplayName("Worker de expiração deve expirar holds vencidos, devolver vagas e gravar evento HOLD_EXPIRED")
    void expirationJobReleasesExpiredHolds() {
        User tourist = createUser("Carlos", "carlos@titureco.test", Role.TOURIST);
        AttractionSlot slot = createSlot(new BigDecimal("100.00"), 6, LocalDateTime.now().plusDays(4));

        ReservationRequestDTO req = new ReservationRequestDTO(slot.getAttraction().getId(), null, slot.getId(), 3);
        ReservationResponseDTO created = reservationService.create(req, tourist.getId(), null);

        assertThat(slotRepository.findById(slot.getId()).orElseThrow().getBookedSpots()).isEqualTo(3);

        // Simula expiração do hold
        Reservation entity = reservationRepository.findById(created.id()).orElseThrow();
        entity.setExpiresAt(LocalDateTime.now().minusMinutes(1));
        reservationRepository.save(entity);

        int expiredCount = expirationJob.expirePendingHolds();

        assertThat(expiredCount).isEqualTo(1);
        assertThat(reservationRepository.findById(created.id()).orElseThrow().getStatus()).isEqualTo(Status.EXPIRED);
        assertThat(slotRepository.findById(slot.getId()).orElseThrow().getBookedSpots()).isZero();

        List<ReservationEvent> events = eventRepository.findByReservationIdOrderByCreatedAtAsc(created.id());
        assertThat(events).extracting(ReservationEvent::getEventType)
                .containsExactly("HOLD_CREATED", "HOLD_EXPIRED");
    }

    @Test
    @DisplayName("Passeio gratuito (R$ 0) deve confirmar automaticamente sem hold de pagamento")
    void freeTourConfirmsImmediately() {
        User tourist = createUser("Ana", "ana@titureco.test", Role.TOURIST);
        AttractionSlot slot = createSlot(BigDecimal.ZERO, 10, LocalDateTime.now().plusDays(2));

        ReservationRequestDTO req = new ReservationRequestDTO(slot.getAttraction().getId(), null, slot.getId(), 2);
        ReservationResponseDTO res = reservationService.create(req, tourist.getId(), null);

        assertThat(res.status()).isEqualTo(Status.CONFIRMED);
        assertThat(res.expiresAt()).isNull();
        assertThat(res.totalAmount()).isEqualByComparingTo("0.00");
        assertThat(slotRepository.findById(slot.getId()).orElseThrow().getBookedSpots()).isEqualTo(2);
    }
}
