ALTER TABLE customer_orders
    ADD COLUMN delivery_latitude NUMERIC(9, 6);

ALTER TABLE customer_orders
    ADD COLUMN delivery_longitude NUMERIC(9, 6);

ALTER TABLE customer_orders
    ADD CONSTRAINT ck_customer_orders_delivery_coordinates CHECK
        ((delivery_latitude IS NULL AND delivery_longitude IS NULL)
         OR (delivery_latitude IS NOT NULL AND delivery_longitude IS NOT NULL
             AND delivery_latitude BETWEEN -90 AND 90 AND delivery_longitude BETWEEN -180 AND 180));

CREATE TABLE dispatch_jobs
(
    order_id         UUID                     NOT NULL,
    status           VARCHAR(20)              NOT NULL,
    active_offer_id  UUID,
    last_error       VARCHAR(255),
    version          BIGINT                   NOT NULL DEFAULT 0,
    created_at       TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at       TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_dispatch_jobs PRIMARY KEY (order_id),
    CONSTRAINT fk_dispatch_jobs_order FOREIGN KEY (order_id) REFERENCES customer_orders (id),
    CONSTRAINT uq_dispatch_jobs_active_offer UNIQUE (active_offer_id),
    CONSTRAINT ck_dispatch_jobs_status CHECK
        (status IN ('QUEUED', 'SEARCHING', 'OFFERED', 'ASSIGNED', 'EXHAUSTED', 'CANCELLED'))
);

CREATE TABLE rider_offers
(
    id              UUID                     NOT NULL,
    order_id        UUID                     NOT NULL,
    rider_id        UUID                     NOT NULL,
    attempt_number  INTEGER                  NOT NULL,
    status          VARCHAR(20)              NOT NULL,
    distance_meters NUMERIC(12, 3)           NOT NULL,
    created_at      TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    expires_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    responded_at    TIMESTAMP WITH TIME ZONE,
    CONSTRAINT pk_rider_offers PRIMARY KEY (id),
    CONSTRAINT fk_rider_offers_order FOREIGN KEY (order_id) REFERENCES customer_orders (id),
    CONSTRAINT fk_rider_offers_rider FOREIGN KEY (rider_id) REFERENCES rider_profiles (rider_id),
    CONSTRAINT uq_rider_offers_order_rider UNIQUE (order_id, rider_id),
    CONSTRAINT uq_rider_offers_attempt UNIQUE (order_id, attempt_number),
    CONSTRAINT ck_rider_offers_attempt CHECK (attempt_number > 0),
    CONSTRAINT ck_rider_offers_distance CHECK (distance_meters >= 0),
    CONSTRAINT ck_rider_offers_status CHECK (status IN ('PENDING', 'ACCEPTED', 'EXPIRED', 'CANCELLED')),
    CONSTRAINT ck_rider_offers_expiry CHECK (expires_at > created_at)
);

ALTER TABLE dispatch_jobs
    ADD CONSTRAINT fk_dispatch_jobs_active_offer FOREIGN KEY (active_offer_id) REFERENCES rider_offers (id);

CREATE INDEX ix_rider_offers_rider_pending_expiry ON rider_offers (rider_id, status, expires_at);
CREATE INDEX ix_rider_offers_order_history ON rider_offers (order_id, attempt_number);
CREATE INDEX ix_dispatch_jobs_status_updated ON dispatch_jobs (status, updated_at);

CREATE TABLE dispatch_outbox_events
(
    id               UUID                     NOT NULL,
    order_id         UUID                     NOT NULL,
    event_type       VARCHAR(40)              NOT NULL,
    attempt_count    INTEGER                  NOT NULL DEFAULT 0,
    next_attempt_at  TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_at       TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    published_at     TIMESTAMP WITH TIME ZONE,
    last_failure     VARCHAR(500),
    CONSTRAINT pk_dispatch_outbox_events PRIMARY KEY (id),
    CONSTRAINT uq_dispatch_outbox_order UNIQUE (order_id),
    CONSTRAINT fk_dispatch_outbox_order FOREIGN KEY (order_id) REFERENCES customer_orders (id),
    CONSTRAINT ck_dispatch_outbox_type CHECK (event_type IN ('ORDER_READY')),
    CONSTRAINT ck_dispatch_outbox_attempt_count CHECK (attempt_count >= 0)
);

CREATE INDEX ix_dispatch_outbox_due ON dispatch_outbox_events (published_at, next_attempt_at, created_at);