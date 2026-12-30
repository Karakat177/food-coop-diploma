CREATE TABLE catalogue.product (
    id                     BIGSERIAL PRIMARY KEY,
    supplier_id            BIGINT NOT NULL,
    supplier_name          TEXT NOT NULL,
    name_kk                TEXT NOT NULL,
    name_ru                TEXT NOT NULL,
    category               TEXT NOT NULL,
    unit                   TEXT NOT NULL CHECK (unit IN ('KG','L','PCS')),
    ssfp                   BOOLEAN NOT NULL DEFAULT FALSE,
    wholesale_price        NUMERIC(12,2) NOT NULL CHECK (wholesale_price > 0),
    min_order_qty          NUMERIC(12,3) NOT NULL CHECK (min_order_qty > 0),
    available_qty          NUMERIC(12,3) NOT NULL CHECK (available_qty >= 0),
    retail_reference_price NUMERIC(12,2),
    social_discount_pct    NUMERIC(5,2) NOT NULL DEFAULT 0 CHECK (social_discount_pct BETWEEN 0 AND 50),
    active                 BOOLEAN NOT NULL DEFAULT TRUE,
    created_at             TIMESTAMPTZ NOT NULL
);
CREATE INDEX product_supplier ON catalogue.product (supplier_id);
CREATE TABLE catalogue.price_tier (
    product_id BIGINT NOT NULL REFERENCES catalogue.product (id),
    from_qty   NUMERIC(12,3) NOT NULL CHECK (from_qty > 0),
    price      NUMERIC(12,2) NOT NULL CHECK (price > 0),
    PRIMARY KEY (product_id, from_qty)
);
