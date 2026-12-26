CREATE TABLE order_status_events
(
    id          UUID                     NOT NULL,
    order_id    UUID                     NOT NULL,
    status      VARCHAR(20)              NOT NULL,
    actor_id    UUID,
    occurred_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_order_status_events PRIMARY KEY (id),
    CONSTRAINT fk_order_status_events_order FOREIGN KEY (order_id) REFERENCES customer_orders (id),
    CONSTRAINT fk_order_status_events_actor FOREIGN KEY (actor_id) REFERENCES app_users (id),
    CONSTRAINT ck_order_status_events_status CHECK
        (status IN ('PLACED', 'ACCEPTED', 'READY', 'PICKED_UP', 'DELIVERED', 'CANCELLED'))
);

CREATE INDEX ix_order_status_events_order_time ON order_status_events (order_id, occurred_at);