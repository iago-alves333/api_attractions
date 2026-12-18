package br.ufpb.iago.backend.messaging;

import br.ufpb.iago.backend.exception.NotificationDeliveryException;
import br.ufpb.iago.backend.messaging.contract.EventEnvelopeV1;
import br.ufpb.iago.backend.messaging.contract.ReservationEventPayloadV1;
import br.ufpb.iago.backend.metrics.ProMetrics;
import br.ufpb.iago.backend.service.DlqService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.rabbitmq.client.Channel;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class NotificationRabbitConsumerTest {

    @Mock
    private NotificationDeliveryProcessor deliveryProcessor;

    @Mock
    private DlqService dlqService;

    @Mock
    private RabbitTemplate rabbitTemplate;

    @Mock
    private ProMetrics proMetrics;

    @Mock
    private Channel channel;

    private ObjectMapper objectMapper;
    private NotificationRabbitConsumer consumer;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
        consumer = new NotificationRabbitConsumer(
                deliveryProcessor, dlqService, rabbitTemplate, objectMapper, new TraceContextHelper());
        consumer.setProMetrics(proMetrics);
    }

    private Message buildMessage(int version, int retryCount) throws Exception {
        UUID eventId = UUID.randomUUID();
        UUID resId = UUID.randomUUID();
        ReservationEventPayloadV1 payload = new ReservationEventPayloadV1(
                resId, UUID.randomUUID(), "turista@example.com", "Ana", "Farol", "PAYMENT_APPROVED", null);
        EventEnvelopeV1<ReservationEventPayloadV1> envelope = new EventEnvelopeV1<>(
                eventId, "PAYMENT_APPROVED", version, Instant.now(), resId, "titureco-backend", payload);
        String json = objectMapper.writeValueAsString(envelope);

        return MessageBuilder.withBody(json.getBytes(StandardCharsets.UTF_8))
                .setContentType(MessageProperties.CONTENT_TYPE_JSON)
                .setHeader(MessagingConstants.HEADER_EVENT_ID, eventId.toString())
                .setHeader(MessagingConstants.HEADER_EVENT_VERSION, String.valueOf(version))
                .setHeader(MessagingConstants.HEADER_EVENT_TYPE, "PAYMENT_APPROVED")
                .setHeader(MessagingConstants.HEADER_RETRY_COUNT, retryCount)
                .setHeader(MessagingConstants.HEADER_ORIGINAL_ROUTING_KEY, "reservation.payment_approved.v1")
                .build();
    }

    @Test
    @DisplayName("Deve processar mensagem válida e enviar ACK manual")
    void processesValidMessageAndAcks() throws Exception {
        Message msg = buildMessage(1, 0);

        consumer.onMessage(msg, channel, 7L);

        verify(deliveryProcessor).processIdempotently(any());
        verify(dlqService, never()).recordAndPublishDlq(any(), any(), anyInt(), any(), any(), any(), anyInt(), any());
        verify(channel).basicAck(7L, false);
    }

    @Test
    @DisplayName("Deve rotear falha na 1ª tentativa para fila retry.5s")
    void routesFirstFailureToRetry1() throws Exception {
        Message msg = buildMessage(1, 0);
        doThrow(new NotificationDeliveryException("SMTP down")).when(deliveryProcessor).processIdempotently(any());

        consumer.onMessage(msg, channel, 8L);

        verify(rabbitTemplate).send(
                eq(MessagingConstants.EXCHANGE_RETRY),
                eq(MessagingConstants.ROUTING_KEY_RETRY_1),
                any(Message.class)
        );
        verify(proMetrics).recordMessagingRetry(1);
        verify(channel).basicAck(8L, false);
    }

    @Test
    @DisplayName("Deve rotear falha na 2ª tentativa para fila retry.30s")
    void routesSecondFailureToRetry2() throws Exception {
        Message msg = buildMessage(1, 1);
        doThrow(new NotificationDeliveryException("SMTP down")).when(deliveryProcessor).processIdempotently(any());

        consumer.onMessage(msg, channel, 9L);

        verify(rabbitTemplate).send(
                eq(MessagingConstants.EXCHANGE_RETRY),
                eq(MessagingConstants.ROUTING_KEY_RETRY_2),
                any(Message.class)
        );
        verify(proMetrics).recordMessagingRetry(2);
        verify(channel).basicAck(9L, false);
    }

    @Test
    @DisplayName("Deve enviar para DLQ quando retentativas forem esgotadas (retryCount >= 2)")
    void sendsToDlqAfterRetriesExhausted() throws Exception {
        Message msg = buildMessage(1, 2);
        doThrow(new NotificationDeliveryException("SMTP down")).when(deliveryProcessor).processIdempotently(any());

        consumer.onMessage(msg, channel, 10L);

        verify(dlqService).recordAndPublishDlq(
                any(UUID.class), eq("PAYMENT_APPROVED"), eq(1),
                eq("reservation.payment_approved.v1"), anyString(),
                eq("SMTP down"), eq(2), any()
        );
        verify(channel).basicAck(10L, false);
    }

    @Test
    @DisplayName("Deve rejeitar versão desconhecida de contrato direto para DLQ sem retry")
    void sendsUnknownVersionDirectlyToDlq() throws Exception {
        Message msg = buildMessage(99, 0);

        consumer.onMessage(msg, channel, 11L);

        verify(deliveryProcessor, never()).processIdempotently(any());
        verify(dlqService).recordAndPublishDlq(
                any(UUID.class), eq("PAYMENT_APPROVED"), eq(99),
                eq("reservation.payment_approved.v1"), anyString(),
                anyString(), eq(0), any()
        );
        verify(channel).basicAck(11L, false);
    }
}
