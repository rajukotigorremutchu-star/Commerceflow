CREATE TABLE orders (
    id              UUID PRIMARY KEY,
    -- One order per key: this constraint is what stops duplicate checkouts.
    idempotency_key UUID         NOT NULL UNIQUE,
    cart_id         UUID         NOT NULL,
    payment_method  VARCHAR(30)  NOT NULL,
    status          VARCHAR(20)  NOT NULL CHECK (status IN ('PENDING_PAYMENT', 'PAID', 'PAYMENT_FAILED')),
    total_cents     BIGINT       NOT NULL CHECK (total_cents >= 0),
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now()
);

-- Name and price are copied, so later product edits never change a past order.
CREATE TABLE order_items (
    order_id         UUID         NOT NULL REFERENCES orders (id),
    product_id       BIGINT       NOT NULL REFERENCES products (id),
    name             VARCHAR(120) NOT NULL,
    unit_price_cents BIGINT       NOT NULL CHECK (unit_price_cents >= 0),
    quantity         INTEGER      NOT NULL CHECK (quantity > 0),
    PRIMARY KEY (order_id, product_id)
);

CREATE TABLE order_events (
    id         BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    order_id   UUID        NOT NULL REFERENCES orders (id),
    status     VARCHAR(20) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX order_events_order_id ON order_events (order_id);
