-- Titureco Pro — Fase 1: Horários/capacidade, pagamentos, auditoria, idempotência e webhooks

-- 1. Horários e capacidade explícitos por atração
CREATE TABLE attraction_slots (
    id uuid NOT NULL,
    attraction_id uuid NOT NULL,
    start_at timestamp(6) without time zone NOT NULL,
    end_at timestamp(6) without time zone NOT NULL,
    capacity integer NOT NULL,
    booked_spots integer NOT NULL DEFAULT 0,
    price_override numeric(10, 2),
    status varchar(32) NOT NULL DEFAULT 'OPEN',
    version integer NOT NULL DEFAULT 0,
    created_at timestamp(6) without time zone NOT NULL DEFAULT now(),
    CONSTRAINT pk_attraction_slots PRIMARY KEY (id),
    CONSTRAINT fk_attraction_slots_attraction FOREIGN KEY (attraction_id) REFERENCES attractions (id),
    CONSTRAINT uk_attraction_slots_attraction_start UNIQUE (attraction_id, start_at),
    CONSTRAINT ck_attraction_slots_capacity CHECK (capacity > 0),
    CONSTRAINT ck_attraction_slots_booked_spots CHECK (booked_spots >= 0 AND booked_spots <= capacity),
    CONSTRAINT ck_attraction_slots_price_override CHECK (price_override IS NULL OR price_override >= 0),
    CONSTRAINT ck_attraction_slots_time_range CHECK (end_at > start_at),
    CONSTRAINT ck_attraction_slots_status CHECK (status IN ('OPEN', 'CANCELLED'))
);

CREATE INDEX idx_attraction_slots_attraction_start ON attraction_slots (attraction_id, start_at);

-- 2. Evolução de reservas (slot, quantidade, snapshot financeiro e expiração de hold)
ALTER TABLE reservations ADD COLUMN slot_id uuid;
ALTER TABLE reservations ADD COLUMN quantity integer NOT NULL DEFAULT 1;
ALTER TABLE reservations ADD COLUMN unit_price numeric(10, 2) NOT NULL DEFAULT 0;
ALTER TABLE reservations ADD COLUMN total_amount numeric(10, 2) NOT NULL DEFAULT 0;
ALTER TABLE reservations ADD COLUMN expires_at timestamp(6) without time zone;

ALTER TABLE reservations
    ADD CONSTRAINT fk_reservations_slot FOREIGN KEY (slot_id) REFERENCES attraction_slots (id);
ALTER TABLE reservations
    ADD CONSTRAINT ck_reservations_quantity CHECK (quantity >= 1);
ALTER TABLE reservations
    ADD CONSTRAINT ck_reservations_unit_price CHECK (unit_price >= 0);
ALTER TABLE reservations
    ADD CONSTRAINT ck_reservations_total_amount CHECK (total_amount >= 0);

ALTER TABLE reservations DROP CONSTRAINT IF EXISTS reservations_status_check;
ALTER TABLE reservations ADD CONSTRAINT reservations_status_check
    CHECK (status IN ('PENDING', 'PENDING_PAYMENT', 'CONFIRMED', 'CANCELLED', 'COMPLETED', 'EXPIRED'));

CREATE INDEX idx_reservations_slot_id ON reservations (slot_id);
CREATE INDEX idx_reservations_pending_expires
    ON reservations (expires_at)
    WHERE status = 'PENDING_PAYMENT';

-- 3. Pagamentos (Mercado Pago Checkout Pro / Mock — zero dados de cartão)
CREATE TABLE payments (
    id uuid NOT NULL,
    reservation_id uuid NOT NULL,
    provider varchar(32) NOT NULL,
    provider_preference_id varchar(255),
    provider_payment_id varchar(255),
    status varchar(32) NOT NULL,
    amount numeric(10, 2) NOT NULL,
    currency varchar(3) NOT NULL DEFAULT 'BRL',
    checkout_url text,
    refund_id varchar(255),
    paid_at timestamp(6) without time zone,
    refunded_at timestamp(6) without time zone,
    created_at timestamp(6) without time zone NOT NULL DEFAULT now(),
    updated_at timestamp(6) without time zone NOT NULL DEFAULT now(),
    CONSTRAINT pk_payments PRIMARY KEY (id),
    CONSTRAINT fk_payments_reservation FOREIGN KEY (reservation_id) REFERENCES reservations (id),
    CONSTRAINT ck_payments_provider CHECK (provider IN ('MERCADO_PAGO', 'MOCK')),
    CONSTRAINT ck_payments_status CHECK (status IN ('CREATED', 'PENDING', 'APPROVED', 'REJECTED', 'CANCELLED', 'REFUNDED', 'EXPIRED')),
    CONSTRAINT ck_payments_amount CHECK (amount >= 0)
);

CREATE INDEX idx_payments_reservation_id ON payments (reservation_id);
CREATE UNIQUE INDEX uk_payments_provider_payment_id
    ON payments (provider_payment_id)
    WHERE provider_payment_id IS NOT NULL;

-- 4. Trilha append-only de auditoria de transições de reserva
CREATE TABLE reservation_events (
    id uuid NOT NULL,
    reservation_id uuid NOT NULL,
    event_type varchar(64) NOT NULL,
    from_status varchar(32),
    to_status varchar(32),
    actor_type varchar(32) NOT NULL,
    actor_id uuid,
    reason varchar(500),
    metadata jsonb,
    created_at timestamp(6) without time zone NOT NULL DEFAULT now(),
    CONSTRAINT pk_reservation_events PRIMARY KEY (id),
    CONSTRAINT fk_reservation_events_reservation FOREIGN KEY (reservation_id) REFERENCES reservations (id),
    CONSTRAINT ck_reservation_events_actor_type CHECK (actor_type IN ('TOURIST', 'GUIDE', 'ADMIN', 'SYSTEM', 'WEBHOOK'))
);

CREATE INDEX idx_reservation_events_reservation_created
    ON reservation_events (reservation_id, created_at);

-- 5. Chaves de idempotência para endpoints mutáveis (reservas e checkout)
CREATE TABLE idempotency_keys (
    idempotency_key varchar(128) NOT NULL,
    user_id uuid NOT NULL,
    endpoint varchar(128) NOT NULL,
    request_hash varchar(64) NOT NULL,
    response_status integer NOT NULL,
    response_body jsonb,
    created_at timestamp(6) without time zone NOT NULL DEFAULT now(),
    expires_at timestamp(6) without time zone NOT NULL,
    CONSTRAINT pk_idempotency_keys PRIMARY KEY (idempotency_key)
);

CREATE INDEX idx_idempotency_keys_expires_at ON idempotency_keys (expires_at);

-- 6. Deduplicação persistente de webhooks recebidos
CREATE TABLE webhook_events (
    id uuid NOT NULL,
    provider varchar(32) NOT NULL,
    provider_event_id varchar(255) NOT NULL,
    topic varchar(64),
    resource_id varchar(255),
    payload jsonb,
    status varchar(32) NOT NULL,
    processed_at timestamp(6) without time zone NOT NULL DEFAULT now(),
    CONSTRAINT pk_webhook_events PRIMARY KEY (id),
    CONSTRAINT uk_webhook_events_provider_event UNIQUE (provider, provider_event_id),
    CONSTRAINT ck_webhook_events_status CHECK (status IN ('PROCESSED', 'IGNORED', 'FAILED'))
);
