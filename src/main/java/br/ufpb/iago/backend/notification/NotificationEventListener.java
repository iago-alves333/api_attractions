package br.ufpb.iago.backend.notification;

import br.ufpb.iago.backend.service.NotificationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
public class NotificationEventListener {

    private static final Logger log = LoggerFactory.getLogger(NotificationEventListener.class);

    private final NotificationService notificationService;

    public NotificationEventListener(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onReservationEvent(ReservationDomainEvent event) {
        try {
            notificationService.handleReservationEvent(event);
        } catch (Exception ex) {
            log.warn("Failed to process reservation notification event: eventType={}, reservationId={}, error={}",
                    event.eventType(), event.reservationId(), ex.getMessage());
        }
    }
}
