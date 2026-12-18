package br.ufpb.iago.backend.messaging.contract;

import java.time.Instant;
import java.util.UUID;

public record EventEnvelopeV1<T>(
        UUID eventId,
        String eventType,
        int eventVersion,
        Instant occurredAt,
        UUID aggregateId,
        String producer,
        T payload
) {
}
