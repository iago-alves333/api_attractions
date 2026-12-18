package br.ufpb.iago.backend.outbox;

import br.ufpb.iago.backend.messaging.MessagingConstants;
import br.ufpb.iago.backend.messaging.TraceContextHelper;
import br.ufpb.iago.backend.messaging.contract.EventEnvelopeV1;
import br.ufpb.iago.backend.messaging.contract.ReservationEventPayloadV1;
import br.ufpb.iago.backend.model.OutboxEvent;
import br.ufpb.iago.backend.model.OutboxStatus;
import br.ufpb.iago.backend.notification.ReservationDomainEvent;
import br.ufpb.iago.backend.repository.OutboxEventRepository;
import br.ufpb.iago.backend.service.NotificationService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.UUID;

@Service
public class OutboxService {

    private final OutboxEventRepository outboxEventRepository;
    private final ObjectMapper objectMapper;
    private final TraceContextHelper traceContextHelper;

    public OutboxService(OutboxEventRepository outboxEventRepository,
                         ObjectMapper objectMapper,
                         TraceContextHelper traceContextHelper) {
        this.outboxEventRepository = outboxEventRepository;
        this.objectMapper = objectMapper;
        this.traceContextHelper = traceContextHelper;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void enqueueReservationEvent(ReservationDomainEvent event) {
        if (event == null || !NotificationService.isNotifiableEvent(event.eventType())) {
            return;
        }
        UUID eventId = UUID.randomUUID();
        ReservationEventPayloadV1 payload = new ReservationEventPayloadV1(
                event.reservationId(),
                event.touristId(),
                event.touristEmail(),
                event.touristName(),
                event.attractionTitle(),
                event.eventType(),
                event.reason()
        );
        EventEnvelopeV1<ReservationEventPayloadV1> envelope = new EventEnvelopeV1<>(
                eventId,
                event.eventType(),
                MessagingConstants.EVENT_VERSION_1,
                Instant.now(),
                event.reservationId(),
                MessagingConstants.PRODUCER_NAME,
                payload
        );

        String json;
        try {
            json = objectMapper.writeValueAsString(envelope);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize outbox event payload", ex);
        }

        OutboxEvent outbox = new OutboxEvent();
        outbox.setId(eventId);
        outbox.setAggregateType("RESERVATION");
        outbox.setAggregateId(event.reservationId());
        outbox.setEventType(event.eventType());
        outbox.setEventVersion(MessagingConstants.EVENT_VERSION_1);
        outbox.setRoutingKey("reservation." + event.eventType().toLowerCase() + ".v1");
        outbox.setPayload(json);
        outbox.setTraceparent(traceContextHelper.currentTraceparent());
        outbox.setStatus(OutboxStatus.PENDING);
        outbox.setAttempts(0);
        outbox.setNextAttemptAt(LocalDateTime.now());
        outboxEventRepository.save(outbox);
    }
}
