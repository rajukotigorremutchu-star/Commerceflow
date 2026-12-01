CREATE TABLE products (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    sku         VARCHAR(40)  NOT NULL UNIQUE,
    name        VARCHAR(120) NOT NULL,
    description TEXT         NOT NULL DEFAULT '',
    price_cents BIGINT       NOT NULL CHECK (price_cents >= 0),
    active      BOOLEAN      NOT NULL DEFAULT TRUE
);

-- The CHECK constraints are the last line of defence against overselling.
CREATE TABLE inventory (
    product_id BIGINT  PRIMARY KEY REFERENCES products (id),
    available  INTEGER NOT NULL CHECK (available >= 0),
    reserved   INTEGER NOT NULL DEFAULT 0 CHECK (reserved >= 0)
);
