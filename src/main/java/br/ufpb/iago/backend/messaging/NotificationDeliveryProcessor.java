package br.ufpb.iago.backend.messaging;

import br.ufpb.iago.backend.messaging.contract.EventEnvelopeV1;
import br.ufpb.iago.backend.messaging.contract.ReservationEventPayloadV1;
import br.ufpb.iago.backend.metrics.ProMetrics;
import br.ufpb.iago.backend.model.ProcessedEvent;
import br.ufpb.iago.backend.model.ProcessedEventId;
import br.ufpb.iago.backend.repository.ProcessedEventRepository;
import br.ufpb.iago.backend.service.NotificationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Provides at-least-once consumption with idempotent deduplication backed by processed_events PK.
 */
@Service
public class NotificationDeliveryProcessor {

    private static final Logger log = LoggerFactory.getLogger(NotificationDeliveryProcessor.class);

    private final ProcessedEventRepository processedEventRepository;
    private final NotificationService notificationService;
    private ProMetrics proMetrics;

    public NotificationDeliveryProcessor(ProcessedEventRepository processedEventRepository,
                                         NotificationService notificationService) {
        this.processedEventRepository = processedEventRepository;
        this.notificationService = notificationService;
    }

    @Autowired(required = false)
    public void setProMetrics(ProMetrics proMetrics) {
        this.proMetrics = proMetrics;
    }

    /**
     * @return true if processed now, false if skipped as a duplicate delivery.
     */
    @Transactional
    public boolean processIdempotently(EventEnvelopeV1<ReservationEventPayloadV1> envelope) {
        ProcessedEventId id = new ProcessedEventId(envelope.eventId(), MessagingConstants.CONSUMER_NOTIFICATIONS);
        if (processedEventRepository.existsById(id)) {
            log.info("Skipping duplicate event delivery: eventId={}, consumer={}",
                    envelope.eventId(), MessagingConstants.CONSUMER_NOTIFICATIONS);
            if (proMetrics != null) {
                proMetrics.recordDuplicateEventSkipped();
            }
            return false;
        }

        notificationService.deliverFromEvent(envelope.payload());
        processedEventRepository.saveAndFlush(new ProcessedEvent(id));
        return true;
    }
}
