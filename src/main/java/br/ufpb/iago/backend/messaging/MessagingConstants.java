package br.ufpb.iago.backend.messaging;

public final class MessagingConstants {

    private MessagingConstants() {
    }

    public static final String EXCHANGE_EVENTS = "titureco.events";
    public static final String EXCHANGE_RETRY = "titureco.events.retry";
    public static final String EXCHANGE_DLX = "titureco.events.dlx";

    public static final String QUEUE_NOTIFICATIONS = "titureco.notifications.q";
    public static final String QUEUE_RETRY_1 = "titureco.notifications.retry.5s.q";
    public static final String QUEUE_RETRY_2 = "titureco.notifications.retry.30s.q";
    public static final String QUEUE_DLQ = "titureco.notifications.dlq";

    public static final String ROUTING_KEY_PATTERN_V1 = "reservation.*.v1";
    public static final String ROUTING_KEY_RETRY_DEAD_LETTER = "reservation.retry.v1";
    public static final String ROUTING_KEY_RETRY_1 = "retry.5s";
    public static final String ROUTING_KEY_RETRY_2 = "retry.30s";
    public static final String ROUTING_KEY_DLQ = "dlq";

    public static final String CONSUMER_NOTIFICATIONS = "notification-consumer";
    public static final String PRODUCER_NAME = "titureco-backend";
    public static final int EVENT_VERSION_1 = 1;

    public static final String HEADER_EVENT_ID = "x-event-id";
    public static final String HEADER_EVENT_VERSION = "x-event-version";
    public static final String HEADER_EVENT_TYPE = "x-event-type";
    public static final String HEADER_RETRY_COUNT = "x-retry-count";
    public static final String HEADER_TRACEPARENT = "traceparent";
    public static final String HEADER_ORIGINAL_ROUTING_KEY = "x-original-routing-key";
}
