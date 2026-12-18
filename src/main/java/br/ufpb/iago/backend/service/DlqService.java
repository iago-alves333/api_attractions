package br.ufpb.iago.backend.service;

import br.ufpb.iago.backend.dto.DlqMessageResponseDTO;
import br.ufpb.iago.backend.exception.BusinessException;
import br.ufpb.iago.backend.exception.ResourceNotFoundException;
import br.ufpb.iago.backend.messaging.MessagingConstants;
import br.ufpb.iago.backend.metrics.ProMetrics;
import br.ufpb.iago.backend.model.DlqMessage;
import br.ufpb.iago.backend.model.DlqStatus;
import br.ufpb.iago.backend.repository.DlqMessageRepository;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.UUID;

@Service
public class DlqService {

    private final DlqMessageRepository dlqMessageRepository;
    private final RabbitTemplate rabbitTemplate;
    private ProMetrics proMetrics;

    public DlqService(DlqMessageRepository dlqMessageRepository, RabbitTemplate rabbitTemplate) {
        this.dlqMessageRepository = dlqMessageRepository;
        this.rabbitTemplate = rabbitTemplate;
    }

    @Autowired(required = false)
    public void setProMetrics(ProMetrics proMetrics) {
        this.proMetrics = proMetrics;
    }

    @Transactional
    public DlqMessage recordAndPublishDlq(UUID eventId,
                                          String eventType,
                                          int eventVersion,
                                          String routingKey,
                                          String payload,
                                          String errorMessage,
                                          int retryCount,
                                          String traceparent) {
        DlqMessage entry = new DlqMessage();
        entry.setEventId(eventId != null ? eventId : UUID.randomUUID());
        entry.setEventType(eventType != null && !eventType.isBlank() ? eventType : "UNKNOWN");
        entry.setEventVersion(eventVersion);
        entry.setRoutingKey(routingKey != null && !routingKey.isBlank()
                ? routingKey
                : MessagingConstants.ROUTING_KEY_RETRY_DEAD_LETTER);
        entry.setPayload(payload != null ? payload : "");
        entry.setErrorMessage(truncate(errorMessage, 2000));
        entry.setRetryCount(retryCount);
        entry.setStatus(DlqStatus.PENDING_REVIEW);
        entry.setTraceparent(traceparent);
        DlqMessage saved = dlqMessageRepository.save(entry);

        var builder = MessageBuilder
                .withBody(entry.getPayload().getBytes(StandardCharsets.UTF_8))
                .setContentType(MessageProperties.CONTENT_TYPE_JSON)
                .setDeliveryMode(MessageDeliveryMode.PERSISTENT)
                .setMessageId(entry.getEventId().toString())
                .setHeader(MessagingConstants.HEADER_EVENT_ID, entry.getEventId().toString())
                .setHeader(MessagingConstants.HEADER_EVENT_VERSION, String.valueOf(eventVersion))
                .setHeader(MessagingConstants.HEADER_EVENT_TYPE, entry.getEventType())
                .setHeader(MessagingConstants.HEADER_RETRY_COUNT, retryCount)
                .setHeader(MessagingConstants.HEADER_ORIGINAL_ROUTING_KEY, entry.getRoutingKey());

        if (traceparent != null && !traceparent.isBlank()) {
            builder.setHeader(MessagingConstants.HEADER_TRACEPARENT, traceparent);
        }

        rabbitTemplate.send(MessagingConstants.EXCHANGE_DLX, MessagingConstants.ROUTING_KEY_DLQ, builder.build());

        if (proMetrics != null) {
            proMetrics.recordMessagingDlq();
        }
        return saved;
    }

    @Transactional(readOnly = true)
    public Page<DlqMessageResponseDTO> list(DlqStatus status, Pageable pageable) {
        Page<DlqMessage> page = (status != null)
                ? dlqMessageRepository.findByStatusOrderByCreatedAtDesc(status, pageable)
                : dlqMessageRepository.findAllByOrderByCreatedAtDesc(pageable);
        return page.map(DlqMessageResponseDTO::from);
    }

    @Transactional
    public DlqMessageResponseDTO reprocess(UUID dlqId) {
        DlqMessage entry = dlqMessageRepository.findById(dlqId)
                .orElseThrow(() -> new ResourceNotFoundException("Mensagem da DLQ não encontrada"));

        if (entry.getStatus() == DlqStatus.REPROCESSED) {
            throw new BusinessException("Mensagem da DLQ já foi reprocessada");
        }

        var builder = MessageBuilder
                .withBody(entry.getPayload().getBytes(StandardCharsets.UTF_8))
                .setContentType(MessageProperties.CONTENT_TYPE_JSON)
                .setDeliveryMode(MessageDeliveryMode.PERSISTENT)
                .setMessageId(entry.getEventId().toString())
                .setHeader(MessagingConstants.HEADER_EVENT_ID, entry.getEventId().toString())
                .setHeader(MessagingConstants.HEADER_EVENT_VERSION, String.valueOf(entry.getEventVersion()))
                .setHeader(MessagingConstants.HEADER_EVENT_TYPE, entry.getEventType())
                .setHeader(MessagingConstants.HEADER_RETRY_COUNT, 0)
                .setHeader(MessagingConstants.HEADER_ORIGINAL_ROUTING_KEY, entry.getRoutingKey());

        if (entry.getTraceparent() != null && !entry.getTraceparent().isBlank()) {
            builder.setHeader(MessagingConstants.HEADER_TRACEPARENT, entry.getTraceparent());
        }

        Message message = builder.build();
        rabbitTemplate.send(MessagingConstants.EXCHANGE_EVENTS, entry.getRoutingKey(), message);

        entry.setStatus(DlqStatus.REPROCESSED);
        entry.setReprocessedAt(LocalDateTime.now());
        DlqMessage saved = dlqMessageRepository.save(entry);
        return DlqMessageResponseDTO.from(saved);
    }

    private String truncate(String value, int maxLen) {
        if (value == null) return null;
        return value.length() > maxLen ? value.substring(0, maxLen) : value;
    }
}
