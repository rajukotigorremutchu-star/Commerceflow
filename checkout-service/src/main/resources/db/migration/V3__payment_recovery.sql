-- SIMULATED provider's own ledger. A real provider would keep this on its side.
-- No foreign key on purpose: the provider does not know about our orders table.
CREATE TABLE simulated_payments (
    order_id     UUID PRIMARY KEY,
    amount_cents BIGINT      NOT NULL,
    outcome      VARCHAR(10) NOT NULL CHECK (outcome IN ('APPROVED', 'DECLINED', 'CANCELLED'))
);

-- A cart can have only one checkout in progress, whatever idempotency key is used.
CREATE UNIQUE INDEX one_pending_order_per_cart ON orders (cart_id) WHERE status = 'PENDING_PAYMENT';
