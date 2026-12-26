CREATE TABLE menu_items
(
    id            UUID                     NOT NULL,
    restaurant_id UUID                     NOT NULL,
    name          VARCHAR(160)             NOT NULL,
    price         NUMERIC(12, 2)           NOT NULL,
    available     BOOLEAN                  NOT NULL DEFAULT TRUE,
    created_at    TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_menu_items PRIMARY KEY (id),
    CONSTRAINT fk_menu_items_restaurant FOREIGN KEY (restaurant_id) REFERENCES app_users (id),
    CONSTRAINT ck_menu_items_price CHECK (price > 0)
);

CREATE INDEX ix_menu_items_restaurant_available ON menu_items (restaurant_id, available);

CREATE TABLE customer_orders
(
    id                UUID                     NOT NULL,
    customer_id       UUID                     NOT NULL,
    restaurant_id     UUID                     NOT NULL,
    assigned_rider_id UUID,
    status            VARCHAR(20)              NOT NULL,
    total             NUMERIC(12, 2)           NOT NULL,
    version           BIGINT                   NOT NULL DEFAULT 0,
    created_at        TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at        TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_customer_orders PRIMARY KEY (id),
    CONSTRAINT fk_customer_orders_customer FOREIGN KEY (customer_id) REFERENCES app_users (id),
    CONSTRAINT fk_customer_orders_restaurant FOREIGN KEY (restaurant_id) REFERENCES app_users (id),
    CONSTRAINT fk_customer_orders_rider FOREIGN KEY (assigned_rider_id) REFERENCES app_users (id),
    CONSTRAINT ck_customer_orders_status CHECK
        (status IN ('PLACED', 'ACCEPTED', 'READY', 'PICKED_UP', 'DELIVERED', 'CANCELLED')),
    CONSTRAINT ck_customer_orders_total CHECK (total >= 0)
);

CREATE INDEX ix_customer_orders_customer_created ON customer_orders (customer_id, created_at DESC);
CREATE INDEX ix_customer_orders_restaurant_status ON customer_orders (restaurant_id, status);
CREATE INDEX ix_customer_orders_rider_status ON customer_orders (assigned_rider_id, status);

CREATE TABLE order_items
(
    id           UUID           NOT NULL,
    order_id     UUID           NOT NULL,
    menu_item_id UUID           NOT NULL,
    line_number  INTEGER        NOT NULL,
    item_name    VARCHAR(160)   NOT NULL,
    unit_price   NUMERIC(12, 2) NOT NULL,
    quantity     INTEGER        NOT NULL,
    CONSTRAINT pk_order_items PRIMARY KEY (id),
    CONSTRAINT fk_order_items_order FOREIGN KEY (order_id) REFERENCES customer_orders (id) ON DELETE CASCADE,
    CONSTRAINT fk_order_items_menu_item FOREIGN KEY (menu_item_id) REFERENCES menu_items (id),
    CONSTRAINT uq_order_items_line UNIQUE (order_id, line_number),
    CONSTRAINT ck_order_items_unit_price CHECK (unit_price > 0),
    CONSTRAINT ck_order_items_quantity CHECK (quantity > 0),
    CONSTRAINT ck_order_items_line_number CHECK (line_number >= 0)
);

CREATE TABLE order_idempotency_keys
(
    customer_id      UUID                     NOT NULL,
    idempotency_key  VARCHAR(128)             NOT NULL,
    request_hash     VARCHAR(64)              NOT NULL,
    order_id         UUID                     NOT NULL,
    created_at       TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_order_idempotency_keys PRIMARY KEY (customer_id, idempotency_key),
    CONSTRAINT fk_order_idempotency_customer FOREIGN KEY (customer_id) REFERENCES app_users (id),
    CONSTRAINT fk_order_idempotency_order FOREIGN KEY (order_id) REFERENCES customer_orders (id)
);