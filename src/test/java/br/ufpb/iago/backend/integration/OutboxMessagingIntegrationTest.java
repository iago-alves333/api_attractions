package br.ufpb.iago.backend.integration;

import br.ufpb.iago.backend.messaging.MessagingConstants;
import br.ufpb.iago.backend.messaging.NotificationDeliveryProcessor;
import br.ufpb.iago.backend.messaging.NotificationRabbitConsumer;
import br.ufpb.iago.backend.messaging.RabbitTopologyConfig;
import br.ufpb.iago.backend.messaging.TraceContextHelper;
import br.ufpb.iago.backend.metrics.ProMetrics;
import br.ufpb.iago.backend.model.ActorType;
import br.ufpb.iago.backend.model.Attraction;
import br.ufpb.iago.backend.model.DlqMessage;
import br.ufpb.iago.backend.model.DlqStatus;
import br.ufpb.iago.backend.model.NotificationLog;
import br.ufpb.iago.backend.model.NotificationStatus;
import br.ufpb.iago.backend.model.OutboxEvent;
import br.ufpb.iago.backend.model.OutboxStatus;
import br.ufpb.iago.backend.model.ProcessedEventId;
import br.ufpb.iago.backend.model.Reservation;
import br.ufpb.iago.backend.model.Role;
import br.ufpb.iago.backend.model.Status;
import br.ufpb.iago.backend.model.User;
import br.ufpb.iago.backend.notification.NotificationMessage;
import br.ufpb.iago.backend.notification.NotificationSender;
import br.ufpb.iago.backend.outbox.OutboxRelayJob;
import br.ufpb.iago.backend.outbox.OutboxService;
import br.ufpb.iago.backend.repository.AttractionRepository;
import br.ufpb.iago.backend.repository.DlqMessageRepository;
import br.ufpb.iago.backend.repository.NotificationLogRepository;
import br.ufpb.iago.backend.repository.OutboxEventRepository;
import br.ufpb.iago.backend.repository.ProcessedEventRepository;
import br.ufpb.iago.backend.repository.ReservationRepository;
import br.ufpb.iago.backend.repository.UserRepository;
import br.ufpb.iago.backend.service.DlqService;
import br.ufpb.iago.backend.service.NotificationService;
import br.ufpb.iago.backend.service.ReservationAuditService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.geom.PrecisionModel;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.annotation.EnableRabbit;
import org.springframework.amqp.rabbit.config.SimpleRabbitListenerContainerFactory;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.RabbitMQContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import({
        OutboxMessagingIntegrationTest.TestBeans.class,
        RabbitTopologyConfig.class,
        TraceContextHelper.class,
        ProMetrics.class,
        OutboxService.class,
        OutboxRelayJob.class,
        ReservationAuditService.class,
        NotificationService.class,
        NotificationDeliveryProcessor.class,
        NotificationRabbitConsumer.class,
        DlqService.class
})
@TestPropertySource(properties = {
        "spring.flyway.enabled=true",
        "spring.jpa.hibernate.ddl-auto=validate",
        "titureco.messaging.outbox.enabled=true",
        "titureco.messaging.outbox.poll-ms=600000",
        "titureco.messaging.consumer.enabled=true",
        "titureco.messaging.retry.delay-1-ms=400",
        "titureco.messaging.retry.delay-2-ms=600",
        "spring.rabbitmq.listener.simple.auto-startup=true",
        "spring.rabbitmq.listener.simple.acknowledge-mode=manual"
})
@Testcontainers(disabledWithoutDocker = true)
class OutboxMessagingIntegrationTest {

    private static final GeometryFactory GF = new GeometryFactory(new PrecisionModel(), 4326);

    static {
        if (System.getProperty("api.version") == null) {
            System.setProperty("api.version", "1.44");
        }
    }

    private static final DockerImageName POSTGIS_IMAGE = DockerImageName.parse("postgis/postgis:15-3.3")
            .asCompatibleSubstituteFor("postgres");

    @Container
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>(POSTGIS_IMAGE)
            .withDatabaseName("titureco_outbox_test")
            .withUsername("postgres")
            .withPassword("postgres");

    @Container
    static final RabbitMQContainer rabbitmq = new RabbitMQContainer("rabbitmq:3.13-management-alpine");

    @DynamicPropertySource
    static void registerProps(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
    }

    @TestConfiguration
    @EnableRabbit
    static class TestBeans {
        static final AtomicBoolean FAIL_SENDER = new AtomicBoolean(false);
        static final AtomicInteger SEND_CALLS = new AtomicInteger(0);

        @Bean
        ObjectMapper objectMapper() {
            return new ObjectMapper().registerModule(new JavaTimeModule());
        }

        @Bean
        MeterRegistry meterRegistry() {
            return new SimpleMeterRegistry();
        }

        @Bean
        ConnectionFactory rabbitConnectionFactory() {
            CachingConnectionFactory factory = new CachingConnectionFactory(rabbitmq.getHost(), rabbitmq.getAmqpPort());
            factory.setUsername(rabbitmq.getAdminUsername());
            factory.setPassword(rabbitmq.getAdminPassword());
            factory.setPublisherConfirmType(CachingConnectionFactory.ConfirmType.CORRELATED);
            factory.setPublisherReturns(true);
            return factory;
        }

        @Bean
        RabbitTemplate rabbitTemplate(ConnectionFactory connectionFactory) {
            RabbitTemplate template = new RabbitTemplate(connectionFactory);
            template.setMandatory(true);
            return template;
        }

        @Bean
        RabbitAdmin rabbitAdmin(ConnectionFactory connectionFactory) {
            return new RabbitAdmin(connectionFactory);
        }

        @Bean
        SimpleRabbitListenerContainerFactory rabbitListenerContainerFactory(ConnectionFactory connectionFactory) {
            SimpleRabbitListenerContainerFactory factory = new SimpleRabbitListenerContainerFactory();
            factory.setConnectionFactory(connectionFactory);
            factory.setAcknowledgeMode(org.springframework.amqp.core.AcknowledgeMode.MANUAL);
            return factory;
        }

        @Bean
        NotificationSender notificationSender() {
            return new NotificationSender() {
                @Override
                public SendResult send(NotificationMessage message) {
                    SEND_CALLS.incrementAndGet();
                    if (FAIL_SENDER.get()) {
                        return new SendResult(false, "Simulated SMTP outage");
                    }
                    return new SendResult(true, null);
                }

                @Override
                public String providerName() {
                    return "mock-test";
                }
            };
        }
    }

    @Autowired private UserRepository userRepository;
    @Autowired private AttractionRepository attractionRepository;
    @Autowired private ReservationRepository reservationRepository;
    @Autowired private ReservationAuditService auditService;
    @Autowired private OutboxEventRepository outboxEventRepository;
    @Autowired private OutboxRelayJob outboxRelayJob;
    @Autowired private ProcessedEventRepository processedEventRepository;
    @Autowired private NotificationLogRepository notificationLogRepository;
    @Autowired private DlqMessageRepository dlqMessageRepository;
    @Autowired private DlqService dlqService;
    @Autowired private RabbitTemplate rabbitTemplate;
    @Autowired private TransactionTemplate transactionTemplate;

    private Reservation reservation;
    private User tourist;

    @BeforeEach
    void setUp() {
        dlqMessageRepository.deleteAll();
        notificationLogRepository.deleteAll();
        processedEventRepository.deleteAll();
        outboxEventRepository.deleteAll();
        TestBeans.FAIL_SENDER.set(false);
        TestBeans.SEND_CALLS.set(0);

        String suffix = UUID.randomUUID().toString().substring(0, 8);
        User guide = new User();
        guide.setName("Guia Teste");
        guide.setEmail("guia-" + suffix + "@titureco.test");
        guide.setPassword("hashed");
        guide.setRole(Role.GUIDE);
        guide = userRepository.save(guide);

        tourist = new User();
        tourist.setName("Turista Teste");
        tourist.setEmail("turista-" + suffix + "@titureco.test");
        tourist.setPassword("hashed");
        tourist.setRole(Role.TOURIST);
        tourist = userRepository.save(tourist);

        Attraction attraction = new Attraction();
        attraction.setTitle("Farol do Cabo Branco");
        attraction.setDescription("Passeio teste");
        attraction.setPrice(BigDecimal.valueOf(80));
        attraction.setAvailableSpots(10);
        attraction.setLocation(GF.createPoint(new Coordinate(-34.84, -7.12)));
        attraction.setGuide(guide);
        attraction = attractionRepository.save(attraction);

        Reservation res = new Reservation();
        res.setTourist(tourist);
        res.setAttraction(attraction);
        res.setQuantity(1);
        res.setUnitPrice(BigDecimal.valueOf(80));
        res.setTotalAmount(BigDecimal.valueOf(80));
        res.setStatus(Status.CONFIRMED);
        res.setReservedFor(LocalDateTime.now().plusDays(3));
        reservation = reservationRepository.save(res);
    }

    @Test
    @DisplayName("Atomicidade Outbox → RabbitMQ → consumo idempotente (at-least-once sem duplicidade)")
    void outboxPublishesAndConsumerDeduplicatesAtLeastOnce() throws Exception {
        transactionTemplate.executeWithoutResult(status -> auditService.record(
                reservation, "PAYMENT_APPROVED", Status.PENDING_PAYMENT, Status.CONFIRMED,
                ActorType.WEBHOOK, null, null, Map.of()
        ));

        List<OutboxEvent> pending = outboxEventRepository.findAll();
        assertThat(pending).hasSize(1);
        OutboxEvent outbox = pending.get(0);
        assertThat(outbox.getStatus()).isEqualTo(OutboxStatus.PENDING);
        assertThat(outbox.getEventVersion()).isEqualTo(1);
        assertThat(outbox.getRoutingKey()).isEqualTo("reservation.payment_approved.v1");

        int published = outboxRelayJob.relayPendingBatch();
        assertThat(published).isEqualTo(1);

        waitUntil(() -> notificationLogRepository.count() == 1, Duration.ofSeconds(10));

        assertThat(processedEventRepository.existsById(
                new ProcessedEventId(outbox.getId(), MessagingConstants.CONSUMER_NOTIFICATIONS))).isTrue();
        assertThat(TestBeans.SEND_CALLS.get()).isEqualTo(1);

        // Simulate duplicate broker delivery (at-least-once) with the exact same eventId.
        Message duplicate = MessageBuilder
                .withBody(outbox.getPayload().getBytes(StandardCharsets.UTF_8))
                .setContentType(MessageProperties.CONTENT_TYPE_JSON)
                .setHeader(MessagingConstants.HEADER_EVENT_ID, outbox.getId().toString())
                .setHeader(MessagingConstants.HEADER_EVENT_VERSION, "1")
                .setHeader(MessagingConstants.HEADER_EVENT_TYPE, outbox.getEventType())
                .setHeader(MessagingConstants.HEADER_RETRY_COUNT, 0)
                .setHeader(MessagingConstants.HEADER_ORIGINAL_ROUTING_KEY, outbox.getRoutingKey())
                .build();
        rabbitTemplate.send(MessagingConstants.EXCHANGE_EVENTS, outbox.getRoutingKey(), duplicate);

        // Give the consumer time to receive and deduplicate the duplicate message.
        Thread.sleep(700);

        assertThat(TestBeans.SEND_CALLS.get()).isEqualTo(1);
        assertThat(notificationLogRepository.count()).isEqualTo(1);
        assertThat(outboxEventRepository.findById(outbox.getId()).orElseThrow().getStatus())
                .isEqualTo(OutboxStatus.PUBLISHED);
    }

    @Test
    @DisplayName("Falha no envio percorre retries TTL+DLX até DLQ e reprocessamento entrega com sucesso")
    void failureGoesThroughRetriesToDlqAndReprocesses() throws Exception {
        TestBeans.FAIL_SENDER.set(true);

        transactionTemplate.executeWithoutResult(status -> auditService.record(
                reservation, "RESERVATION_CONFIRMED", Status.PENDING, Status.CONFIRMED,
                ActorType.GUIDE, null, null, Map.of()
        ));

        outboxRelayJob.relayPendingBatch();

        waitUntil(() -> dlqMessageRepository.count() == 1, Duration.ofSeconds(15));

        DlqMessage dlq = dlqMessageRepository.findByStatusOrderByCreatedAtDesc(
                DlqStatus.PENDING_REVIEW, PageRequest.of(0, 10)).getContent().get(0);
        assertThat(dlq.getEventVersion()).isEqualTo(1);
        assertThat(dlq.getRetryCount()).isEqualTo(2);
        assertThat(dlq.getErrorMessage()).contains("Simulated SMTP outage");
        assertThat(notificationLogRepository.count()).isZero();
        // Initial try + 2 retries = 3 send attempts.
        assertThat(TestBeans.SEND_CALLS.get()).isEqualTo(3);

        // Restore sender and reprocess from DLQ.
        TestBeans.FAIL_SENDER.set(false);
        var reprocessed = dlqService.reprocess(dlq.getId());
        assertThat(reprocessed.status()).isEqualTo(DlqStatus.REPROCESSED);
        assertThat(reprocessed.reprocessedAt()).isNotNull();

        waitUntil(() -> notificationLogRepository.count() == 1, Duration.ofSeconds(10));

        NotificationLog savedLog = notificationLogRepository.findAll().get(0);
        assertThat(savedLog.getStatus()).isEqualTo(NotificationStatus.SENT);
        assertThat(processedEventRepository.existsById(
                new ProcessedEventId(dlq.getEventId(), MessagingConstants.CONSUMER_NOTIFICATIONS))).isTrue();
    }

    private void waitUntil(java.util.function.BooleanSupplier condition, Duration timeout) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        while (System.currentTimeMillis() < deadline) {
            if (condition.getAsBoolean()) {
                return;
            }
            Thread.sleep(100);
        }
        assertThat(condition.getAsBoolean()).as("Condition timed out after %s", timeout).isTrue();
    }
}
