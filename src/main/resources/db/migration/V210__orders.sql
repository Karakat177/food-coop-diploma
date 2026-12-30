CREATE TABLE orders.supplier_order (
    id                     BIGSERIAL PRIMARY KEY,
    pool_id                BIGINT NOT NULL UNIQUE,
    supplier_id            BIGINT NOT NULL,
    district_id            BIGINT NOT NULL,
    pickup_address         TEXT NOT NULL,
    expected_delivery_date DATE NOT NULL,
    total                  NUMERIC(12,2) NOT NULL,
    status                 TEXT NOT NULL CHECK (status IN ('NEW','CONFIRMED','DELIVERED')),
    funds_released_at      TIMESTAMPTZ NOT NULL,
    created_at             TIMESTAMPTZ NOT NULL,
    delivered_at           TIMESTAMPTZ
);
CREATE INDEX supplier_order_supplier ON orders.supplier_order (supplier_id);
CREATE TABLE orders.order_item (
    id           BIGSERIAL PRIMARY KEY,
    order_id     BIGINT NOT NULL REFERENCES orders.supplier_order (id),
    product_id   BIGINT NOT NULL,
    name_kk      TEXT NOT NULL,
    name_ru      TEXT NOT NULL,
    unit         TEXT NOT NULL,
    qty          NUMERIC(12,3) NOT NULL,
    unit_price   NUMERIC(12,2) NOT NULL,
    amount       NUMERIC(12,2) NOT NULL,
    retail_price NUMERIC(12,2)
);
CREATE TABLE orders.supplier_review (
    id                BIGSERIAL PRIMARY KEY,
    pool_id           BIGINT NOT NULL,
    supplier_id       BIGINT NOT NULL,
    family_id         BIGINT NOT NULL,
    rating            INT NOT NULL CHECK (rating BETWEEN 1 AND 5),
    comment           TEXT,
    delivered_on_time BOOLEAN NOT NULL,
    created_at        TIMESTAMPTZ NOT NULL,
    UNIQUE (pool_id, family_id)
);
CREATE INDEX supplier_review_supplier ON orders.supplier_review (supplier_id);
