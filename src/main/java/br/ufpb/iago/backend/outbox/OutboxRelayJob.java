package br.ufpb.iago.backend.outbox;

import br.ufpb.iago.backend.messaging.MessagingConstants;
import br.ufpb.iago.backend.messaging.TraceContextHelper;
import br.ufpb.iago.backend.metrics.ProMetrics;
import br.ufpb.iago.backend.model.OutboxEvent;
import br.ufpb.iago.backend.model.OutboxStatus;
import br.ufpb.iago.backend.repository.OutboxEventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.TimeUnit;

@Component
@ConditionalOnProperty(name = "titureco.messaging.outbox.enabled", havingValue = "true", matchIfMissing = true)
public class OutboxRelayJob {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelayJob.class);

    private final OutboxEventRepository outboxEventRepository;
    private final RabbitTemplate rabbitTemplate;
    private final TraceContextHelper traceContextHelper;
    private final int batchSize;
    private final int maxAttempts;
    private ProMetrics proMetrics;

    public OutboxRelayJob(OutboxEventRepository outboxEventRepository,
                          RabbitTemplate rabbitTemplate,
                          TraceContextHelper traceContextHelper,
                          @Value("${titureco.messaging.outbox.batch-size:50}") int batchSize,
                          @Value("${titureco.messaging.outbox.max-attempts:10}") int maxAttempts) {
        this.outboxEventRepository = outboxEventRepository;
        this.rabbitTemplate = rabbitTemplate;
        this.traceContextHelper = traceContextHelper;
        this.batchSize = batchSize;
        this.maxAttempts = maxAttempts;
    }

    @Autowired(required = false)
    public void setProMetrics(ProMetrics proMetrics) {
        this.proMetrics = proMetrics;
    }

    @Scheduled(fixedDelayString = "${titureco.messaging.outbox.poll-ms:2000}")
    public void pollAndPublish() {
        relayPendingBatch();
    }

    @Transactional
    public int relayPendingBatch() {
        List<OutboxEvent> pending = outboxEventRepository.findPendingForPublish(batchSize);
        int publishedCount = 0;

        for (OutboxEvent event : pending) {
            boolean published = publishSingle(event);
            if (published) {
                publishedCount++;
            }
        }
        return publishedCount;
    }

    private boolean publishSingle(OutboxEvent event) {
        try {
            traceContextHelper.runInChildSpan(event.getTraceparent(), "outbox.publish", () -> {
                String activeTraceparent = traceContextHelper.currentTraceparent();
                String traceHeader = activeTraceparent != null ? activeTraceparent : event.getTraceparent();

                var builder = MessageBuilder
                        .withBody(event.getPayload().getBytes(StandardCharsets.UTF_8))
                        .setContentType(MessageProperties.CONTENT_TYPE_JSON)
                        .setDeliveryMode(MessageDeliveryMode.PERSISTENT)
                        .setMessageId(event.getId().toString())
                        .setHeader(MessagingConstants.HEADER_EVENT_ID, event.getId().toString())
                        .setHeader(MessagingConstants.HEADER_EVENT_VERSION, String.valueOf(event.getEventVersion()))
                        .setHeader(MessagingConstants.HEADER_EVENT_TYPE, event.getEventType())
                        .setHeader(MessagingConstants.HEADER_RETRY_COUNT, 0)
                        .setHeader(MessagingConstants.HEADER_ORIGINAL_ROUTING_KEY, event.getRoutingKey());

                if (traceHeader != null && !traceHeader.isBlank()) {
                    builder.setHeader(MessagingConstants.HEADER_TRACEPARENT, traceHeader);
                }

                Message message = builder.build();
                CorrelationData correlationData = new CorrelationData(event.getId().toString());
                rabbitTemplate.send(MessagingConstants.EXCHANGE_EVENTS, event.getRoutingKey(), message, correlationData);

                try {
                    CorrelationData.Confirm confirm = correlationData.getFuture().get(5, TimeUnit.SECONDS);
                    if (confirm == null || !confirm.isAck()) {
                        String reason = confirm != null ? confirm.getReason() : "null confirm";
                        throw new IllegalStateException("RabbitMQ NACK: " + reason);
                    }
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("Interrupted waiting for RabbitMQ confirm", ex);
                } catch (Exception ex) {
                    throw new IllegalStateException("Failed waiting for RabbitMQ publisher confirm: " + ex.getMessage(), ex);
                }
            });

            event.setStatus(OutboxStatus.PUBLISHED);
            event.setPublishedAt(LocalDateTime.now());
            event.setLastError(null);
            outboxEventRepository.save(event);

            if (proMetrics != null) {
                proMetrics.recordOutboxPublished();
            }
            return true;
        } catch (Exception ex) {
            int nextAttempts = event.getAttempts() + 1;
            event.setAttempts(nextAttempts);
            event.setLastError(truncate(ex.getMessage(), 1000));
            if (nextAttempts >= maxAttempts) {
                event.setStatus(OutboxStatus.FAILED);
                log.error("Outbox event permanently failed after {} attempts: eventId={}, type={}, error={}",
                        nextAttempts, event.getId(), event.getEventType(), ex.getMessage());
            } else {
                long delaySeconds = Math.min(300L, 5L * (1L << Math.min(nextAttempts, 6)));
                event.setNextAttemptAt(LocalDateTime.now().plusSeconds(delaySeconds));
                log.warn("Outbox publish failed (attempt {}/{}), retry in {}s: eventId={}, error={}",
                        nextAttempts, maxAttempts, delaySeconds, event.getId(), ex.getMessage());
            }
            outboxEventRepository.save(event);
            return false;
        }
    }

    private String truncate(String value, int maxLen) {
        if (value == null) return null;
        return value.length() > maxLen ? value.substring(0, maxLen) : value;
    }
}
