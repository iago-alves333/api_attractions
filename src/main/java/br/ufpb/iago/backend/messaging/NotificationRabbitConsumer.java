package br.ufpb.iago.backend.messaging;

import br.ufpb.iago.backend.messaging.contract.EventEnvelopeV1;
import br.ufpb.iago.backend.messaging.contract.ReservationEventPayloadV1;
import br.ufpb.iago.backend.metrics.ProMetrics;
import br.ufpb.iago.backend.service.DlqService;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rabbitmq.client.Channel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.support.AmqpHeaders;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * At-least-once RabbitMQ consumer with idempotent deduplication, TTL+DLX retry backoff, and DLQ archiving.
 */
@Component
@ConditionalOnProperty(name = "titureco.messaging.consumer.enabled", havingValue = "true", matchIfMissing = true)
public class NotificationRabbitConsumer {

    private static final Logger log = LoggerFactory.getLogger(NotificationRabbitConsumer.class);
    private static final TypeReference<EventEnvelopeV1<ReservationEventPayloadV1>> ENVELOPE_TYPE =
            new TypeReference<>() {};

    private final NotificationDeliveryProcessor deliveryProcessor;
    private final DlqService dlqService;
    private final RabbitTemplate rabbitTemplate;
    private final ObjectMapper objectMapper;
    private final TraceContextHelper traceContextHelper;
    private ProMetrics proMetrics;

    public NotificationRabbitConsumer(NotificationDeliveryProcessor deliveryProcessor,
                                      DlqService dlqService,
                                      RabbitTemplate rabbitTemplate,
                                      ObjectMapper objectMapper,
                                      TraceContextHelper traceContextHelper) {
        this.deliveryProcessor = deliveryProcessor;
        this.dlqService = dlqService;
        this.rabbitTemplate = rabbitTemplate;
        this.objectMapper = objectMapper;
        this.traceContextHelper = traceContextHelper;
    }

    @Autowired(required = false)
    public void setProMetrics(ProMetrics proMetrics) {
        this.proMetrics = proMetrics;
    }

    @RabbitListener(queues = MessagingConstants.QUEUE_NOTIFICATIONS)
    public void onMessage(Message message,
                          Channel channel,
                          @Header(AmqpHeaders.DELIVERY_TAG) long deliveryTag) throws IOException {
        MessageProperties props = message.getMessageProperties();
        String body = new String(message.getBody(), StandardCharsets.UTF_8);
        String traceparent = getStringHeader(props, MessagingConstants.HEADER_TRACEPARENT);
        String eventIdRaw = getStringHeader(props, MessagingConstants.HEADER_EVENT_ID);
        String eventType = getStringHeader(props, MessagingConstants.HEADER_EVENT_TYPE);
        String originalRoutingKey = getStringHeader(props, MessagingConstants.HEADER_ORIGINAL_ROUTING_KEY);
        if (originalRoutingKey == null || originalRoutingKey.isBlank()) {
            originalRoutingKey = props.getReceivedRoutingKey();
        }
        int eventVersion = getIntHeader(props, MessagingConstants.HEADER_EVENT_VERSION, 1);
        int retryCount = getIntHeader(props, MessagingConstants.HEADER_RETRY_COUNT, 0);

        UUID eventId = parseUuidOrNull(eventIdRaw);
        String routingKey = originalRoutingKey;

        try {
            traceContextHelper.runInChildSpan(traceparent, "notification.consume", () -> {
                if (eventVersion != MessagingConstants.EVENT_VERSION_1) {
                    log.warn("Unsupported event version={}, sending directly to DLQ: eventId={}", eventVersion, eventId);
                    dlqService.recordAndPublishDlq(
                            eventId, eventType, eventVersion, routingKey, body,
                            "Unsupported event version: " + eventVersion, retryCount, traceparent
                    );
                    return;
                }

                EventEnvelopeV1<ReservationEventPayloadV1> envelope;
                try {
                    envelope = objectMapper.readValue(body, ENVELOPE_TYPE);
                } catch (Exception parseEx) {
                    log.warn("Malformed event payload, sending directly to DLQ: eventId={}, error={}",
                            eventId, parseEx.getMessage());
                    dlqService.recordAndPublishDlq(
                            eventId, eventType, eventVersion, routingKey, body,
                            "Malformed payload: " + parseEx.getMessage(), retryCount, traceparent
                    );
                    return;
                }

                if (envelope.eventId() == null || envelope.payload() == null) {
                    dlqService.recordAndPublishDlq(
                            eventId, eventType, eventVersion, routingKey, body,
                            "Envelope missing eventId or payload", retryCount, traceparent
                    );
                    return;
                }

                try {
                    deliveryProcessor.processIdempotently(envelope);
                } catch (Exception ex) {
                    handleProcessingFailure(envelope, routingKey, body, retryCount, traceparent, ex);
                }
            });
        } finally {
            channel.basicAck(deliveryTag, false);
        }
    }

    private void handleProcessingFailure(EventEnvelopeV1<ReservationEventPayloadV1> envelope,
                                         String originalRoutingKey,
                                         String rawBody,
                                         int retryCount,
                                         String traceparent,
                                         Exception ex) {
        if (retryCount < 2) {
            int nextRetry = retryCount + 1;
            String retryRoutingKey = (retryCount == 0)
                    ? MessagingConstants.ROUTING_KEY_RETRY_1
                    : MessagingConstants.ROUTING_KEY_RETRY_2;

            var builder = MessageBuilder
                    .withBody(rawBody.getBytes(StandardCharsets.UTF_8))
                    .setContentType(MessageProperties.CONTENT_TYPE_JSON)
                    .setDeliveryMode(MessageDeliveryMode.PERSISTENT)
                    .setMessageId(envelope.eventId().toString())
                    .setHeader(MessagingConstants.HEADER_EVENT_ID, envelope.eventId().toString())
                    .setHeader(MessagingConstants.HEADER_EVENT_VERSION, String.valueOf(envelope.eventVersion()))
                    .setHeader(MessagingConstants.HEADER_EVENT_TYPE, envelope.eventType())
                    .setHeader(MessagingConstants.HEADER_RETRY_COUNT, nextRetry)
                    .setHeader(MessagingConstants.HEADER_ORIGINAL_ROUTING_KEY, originalRoutingKey);

            if (traceparent != null && !traceparent.isBlank()) {
                builder.setHeader(MessagingConstants.HEADER_TRACEPARENT, traceparent);
            }

            rabbitTemplate.send(MessagingConstants.EXCHANGE_RETRY, retryRoutingKey, builder.build());
            if (proMetrics != null) {
                proMetrics.recordMessagingRetry(nextRetry);
            }
            log.warn("Notification delivery failed, scheduled retry #{}: eventId={}, route={}, error={}",
                    nextRetry, envelope.eventId(), retryRoutingKey, ex.getMessage());
        } else {
            log.error("Notification delivery exhausted retries (retryCount={}), sending to DLQ: eventId={}, error={}",
                    retryCount, envelope.eventId(), ex.getMessage());
            dlqService.recordAndPublishDlq(
                    envelope.eventId(),
                    envelope.eventType(),
                    envelope.eventVersion(),
                    originalRoutingKey,
                    rawBody,
                    ex.getMessage(),
                    retryCount,
                    traceparent
            );
        }
    }

    private String getStringHeader(MessageProperties props, String name) {
        Object value = props.getHeader(name);
        return value != null ? value.toString() : null;
    }

    private int getIntHeader(MessageProperties props, String name, int defaultValue) {
        Object value = props.getHeader(name);
        if (value == null) return defaultValue;
        if (value instanceof Number n) return n.intValue();
        try {
            return Integer.parseInt(value.toString().trim());
        } catch (NumberFormatException ex) {
            return defaultValue;
        }
    }

    private UUID parseUuidOrNull(String value) {
        if (value == null || value.isBlank()) return null;
        try {
            return UUID.fromString(value.trim());
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }
}
