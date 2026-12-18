package br.ufpb.iago.backend.metrics;

import br.ufpb.iago.backend.model.ActorType;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

/**
 * Métricas de domínio do Titureco Pro expostas via Micrometer/Prometheus em /actuator/prometheus.
 */
@Component
public class ProMetrics {

    private final MeterRegistry registry;

    public ProMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    public void recordReservationCreated(boolean free) {
        registry.counter("titureco.reservations.created", "type", free ? "free" : "paid").increment();
    }

    public void recordOversellRejected() {
        registry.counter("titureco.reservations.oversell.rejected").increment();
    }

    public void recordReservationsExpired(int count) {
        if (count > 0) {
            registry.counter("titureco.reservations.expired").increment(count);
        }
    }

    public void recordWebhookProcessed(String status) {
        registry.counter("titureco.webhooks.processed", "status", status == null ? "unknown" : status).increment();
    }

    public void recordLatePaymentRefunded() {
        registry.counter("titureco.payments.late.refunded").increment();
    }

    public void recordRefundExecuted(ActorType actorType) {
        String actor = actorType != null ? actorType.name().toLowerCase() : "unknown";
        registry.counter("titureco.payments.refunded", "actor", actor).increment();
    }

    public void recordNotification(String status, String channel) {
        registry.counter(
                "titureco.notifications.total",
                "status", status == null ? "unknown" : status.toLowerCase(),
                "channel", channel == null ? "unknown" : channel.toLowerCase()
        ).increment();
    }

    public void recordOutboxPublished() {
        registry.counter("titureco.outbox.published").increment();
    }

    public void recordMessagingRetry(int attempt) {
        registry.counter("titureco.messaging.retries", "attempt", String.valueOf(attempt)).increment();
    }

    public void recordMessagingDlq() {
        registry.counter("titureco.messaging.dlq").increment();
    }

    public void recordDuplicateEventSkipped() {
        registry.counter("titureco.messaging.duplicates.skipped").increment();
    }
}
