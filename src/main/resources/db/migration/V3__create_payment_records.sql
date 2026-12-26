CREATE TABLE payment_webhook_events
(
    event_id          VARCHAR(200)             NOT NULL,
    event_type        VARCHAR(120)             NOT NULL,
    payload_hash      VARCHAR(64)              NOT NULL,
    order_id          UUID,
    amount            NUMERIC(12, 2),
    processing_result VARCHAR(20)              NOT NULL,
    received_at       TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_payment_webhook_events PRIMARY KEY (event_id),
    CONSTRAINT fk_payment_webhook_events_order FOREIGN KEY (order_id) REFERENCES customer_orders (id),
    CONSTRAINT ck_payment_webhook_events_result CHECK (processing_result IN ('PROCESSED', 'IGNORED'))
);

CREATE INDEX ix_payment_webhook_events_order ON payment_webhook_events (order_id);

CREATE TABLE payments
(
    id              UUID                     NOT NULL,
    order_id        UUID                     NOT NULL,
    provider_event_id VARCHAR(200)           NOT NULL,
    amount          NUMERIC(12, 2)           NOT NULL,
    status          VARCHAR(20)              NOT NULL,
    created_at      TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_payments PRIMARY KEY (id),
    CONSTRAINT uq_payments_order UNIQUE (order_id),
    CONSTRAINT uq_payments_provider_event UNIQUE (provider_event_id),
    CONSTRAINT fk_payments_order FOREIGN KEY (order_id) REFERENCES customer_orders (id),
    CONSTRAINT fk_payments_event FOREIGN KEY (provider_event_id) REFERENCES payment_webhook_events (event_id),
    CONSTRAINT ck_payments_amount CHECK (amount > 0),
    CONSTRAINT ck_payments_status CHECK (status IN ('SUCCEEDED'))
);