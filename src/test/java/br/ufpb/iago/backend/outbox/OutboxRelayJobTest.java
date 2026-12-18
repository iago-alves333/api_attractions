package br.ufpb.iago.backend.outbox;

import br.ufpb.iago.backend.messaging.MessagingConstants;
import br.ufpb.iago.backend.messaging.TraceContextHelper;
import br.ufpb.iago.backend.metrics.ProMetrics;
import br.ufpb.iago.backend.model.OutboxEvent;
import br.ufpb.iago.backend.model.OutboxStatus;
import br.ufpb.iago.backend.repository.OutboxEventRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OutboxRelayJobTest {

    @Mock
    private OutboxEventRepository outboxEventRepository;

    @Mock
    private RabbitTemplate rabbitTemplate;

    @Mock
    private ProMetrics proMetrics;

    private OutboxRelayJob relayJob;

    @BeforeEach
    void setUp() {
        relayJob = new OutboxRelayJob(outboxEventRepository, rabbitTemplate, new TraceContextHelper(), 50, 3);
        relayJob.setProMetrics(proMetrics);
    }

    private OutboxEvent buildPendingEvent() {
        OutboxEvent event = new OutboxEvent();
        event.setId(UUID.randomUUID());
        event.setAggregateType("RESERVATION");
        event.setAggregateId(UUID.randomUUID());
        event.setEventType("PAYMENT_APPROVED");
        event.setEventVersion(1);
        event.setRoutingKey("reservation.payment_approved.v1");
        event.setPayload("{\"eventId\":\"" + event.getId() + "\"}");
        event.setTraceparent("00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01");
        event.setStatus(OutboxStatus.PENDING);
        event.setAttempts(0);
        event.setNextAttemptAt(LocalDateTime.now().minusSeconds(1));
        return event;
    }

    @Test
    @DisplayName("Deve publicar evento PENDING com publisher confirm ACK e marcar como PUBLISHED")
    void relayMarksEventPublishedOnAck() {
        OutboxEvent event = buildPendingEvent();
        when(outboxEventRepository.findPendingForPublish(50)).thenReturn(List.of(event));
        doAnswer(inv -> {
            CorrelationData cd = inv.getArgument(3);
            cd.getFuture().complete(new CorrelationData.Confirm(true, null));
            return null;
        }).when(rabbitTemplate).send(
                eq(MessagingConstants.EXCHANGE_EVENTS),
                eq("reservation.payment_approved.v1"),
                any(Message.class),
                any(CorrelationData.class)
        );

        int published = relayJob.relayPendingBatch();

        assertThat(published).isEqualTo(1);
        assertThat(event.getStatus()).isEqualTo(OutboxStatus.PUBLISHED);
        assertThat(event.getPublishedAt()).isNotNull();
        verify(proMetrics).recordOutboxPublished();
        verify(outboxEventRepository).save(event);
    }

    @Test
    @DisplayName("Deve incrementar attempts e agendar backoff exponencial em NACK/falha do broker")
    void relaySchedulesBackoffOnNack() {
        OutboxEvent event = buildPendingEvent();
        LocalDateTime before = LocalDateTime.now();
        when(outboxEventRepository.findPendingForPublish(50)).thenReturn(List.of(event));
        doAnswer(inv -> {
            CorrelationData cd = inv.getArgument(3);
            cd.getFuture().complete(new CorrelationData.Confirm(false, "broker overloaded"));
            return null;
        }).when(rabbitTemplate).send(
                eq(MessagingConstants.EXCHANGE_EVENTS),
                eq("reservation.payment_approved.v1"),
                any(Message.class),
                any(CorrelationData.class)
        );

        int published = relayJob.relayPendingBatch();

        assertThat(published).isZero();
        assertThat(event.getStatus()).isEqualTo(OutboxStatus.PENDING);
        assertThat(event.getAttempts()).isEqualTo(1);
        assertThat(event.getLastError()).contains("broker overloaded");
        assertThat(event.getNextAttemptAt()).isAfter(before.plusSeconds(4));
        verify(outboxEventRepository).save(event);
    }

    @Test
    @DisplayName("Deve marcar evento como FAILED ao atingir maxAttempts")
    void relayMarksFailedWhenMaxAttemptsReached() {
        OutboxEvent event = buildPendingEvent();
        event.setAttempts(2);
        when(outboxEventRepository.findPendingForPublish(50)).thenReturn(List.of(event));
        doAnswer(inv -> {
            throw new RuntimeException("connection refused");
        }).when(rabbitTemplate).send(
                eq(MessagingConstants.EXCHANGE_EVENTS),
                eq("reservation.payment_approved.v1"),
                any(Message.class),
                any(CorrelationData.class)
        );

        int published = relayJob.relayPendingBatch();

        assertThat(published).isZero();
        assertThat(event.getStatus()).isEqualTo(OutboxStatus.FAILED);
        assertThat(event.getAttempts()).isEqualTo(3);
    }
}
