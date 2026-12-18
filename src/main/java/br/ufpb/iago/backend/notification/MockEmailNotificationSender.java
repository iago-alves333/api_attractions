package br.ufpb.iago.backend.notification;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "titureco.notification.provider", havingValue = "mock", matchIfMissing = true)
public class MockEmailNotificationSender implements NotificationSender {

    private static final Logger log = LoggerFactory.getLogger(MockEmailNotificationSender.class);

    @Override
    public SendResult send(NotificationMessage message) {
        log.info("Mock email sent: recipient={}, eventType={}, subject={}, reservationId={}",
                message.recipient(), message.eventType(), message.subject(), message.reservationId());
        return new SendResult(true, null);
    }

    @Override
    public String providerName() {
        return "mock";
    }
}
