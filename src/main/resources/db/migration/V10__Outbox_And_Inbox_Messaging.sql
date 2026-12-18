CREATE TABLE outbox_events (
    id              UUID         PRIMARY KEY,
    aggregate_type  VARCHAR(64)  NOT NULL,
    aggregate_id    UUID         NOT NULL,
    event_type      VARCHAR(64)  NOT NULL,
    event_version   INT          NOT NULL DEFAULT 1,
    routing_key     VARCHAR(128) NOT NULL,
    payload         TEXT         NOT NULL,
    traceparent     VARCHAR(128),
    status          VARCHAR(32)  NOT NULL DEFAULT 'PENDING',
    attempts        INT          NOT NULL DEFAULT 0,
    last_error      TEXT,
    next_attempt_at TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_at      TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    published_at    TIMESTAMP
);

CREATE INDEX idx_outbox_pending
    ON outbox_events (next_attempt_at, created_at)
    WHERE status = 'PENDING';

CREATE TABLE processed_events (
    event_id      UUID         NOT NULL,
    consumer_name VARCHAR(100) NOT NULL,
    processed_at  TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (event_id, consumer_name)
);

CREATE TABLE dlq_messages (
    id             UUID         PRIMARY KEY,
    event_id       UUID         NOT NULL,
    event_type     VARCHAR(64)  NOT NULL,
    event_version  INT          NOT NULL DEFAULT 1,
    routing_key    VARCHAR(128) NOT NULL,
    payload        TEXT         NOT NULL,
    error_message  TEXT,
    retry_count    INT          NOT NULL DEFAULT 0,
    status         VARCHAR(32)  NOT NULL DEFAULT 'PENDING_REVIEW',
    traceparent    VARCHAR(128),
    created_at     TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    reprocessed_at TIMESTAMP
);

CREATE INDEX idx_dlq_messages_status_created
    ON dlq_messages (status, created_at DESC);
