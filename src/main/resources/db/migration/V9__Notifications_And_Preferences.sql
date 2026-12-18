CREATE TABLE user_notification_preferences (
    user_id                 UUID PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    email_booking_confirmed BOOLEAN   NOT NULL DEFAULT TRUE,
    email_payment_updates   BOOLEAN   NOT NULL DEFAULT TRUE,
    email_cancellations     BOOLEAN   NOT NULL DEFAULT TRUE,
    updated_at              TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE notification_logs (
    id             UUID PRIMARY KEY,
    user_id        UUID         NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    reservation_id UUID         REFERENCES reservations(id) ON DELETE SET NULL,
    event_type     VARCHAR(64)  NOT NULL,
    channel        VARCHAR(32)  NOT NULL DEFAULT 'EMAIL',
    recipient      VARCHAR(255) NOT NULL,
    subject        VARCHAR(255) NOT NULL,
    body_preview   TEXT         NOT NULL,
    status         VARCHAR(32)  NOT NULL,
    provider       VARCHAR(32)  NOT NULL,
    created_at     TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_notification_logs_user_created
    ON notification_logs (user_id, created_at DESC);
