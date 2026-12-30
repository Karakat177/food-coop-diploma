CREATE TABLE pools.pickup_point (
    id                  BIGSERIAL PRIMARY KEY,
    name                TEXT NOT NULL,
    address             TEXT NOT NULL,
    opening_hours       TEXT NOT NULL,
    district_id         BIGINT NOT NULL,
    responsible_user_id BIGINT,
    lat                 DOUBLE PRECISION NOT NULL CHECK (lat BETWEEN -90 AND 90),
    lon                 DOUBLE PRECISION NOT NULL CHECK (lon BETWEEN -180 AND 180),
    active              BOOLEAN NOT NULL DEFAULT TRUE,
    location            GEOGRAPHY(POINT, 4326) GENERATED ALWAYS AS (ST_SetSRID(ST_MakePoint(lon, lat), 4326)::geography) STORED
);
CREATE INDEX pickup_point_location ON pools.pickup_point USING GIST (location);

CREATE TABLE pools.pool (
    id                     BIGSERIAL PRIMARY KEY,
    created_by             BIGINT NOT NULL,
    created_by_role        TEXT NOT NULL CHECK (created_by_role IN ('FAMILY','SUPPLIER')),
    supplier_id            BIGINT NOT NULL,
    supplier_name          TEXT NOT NULL,
    pickup_point_id        BIGINT NOT NULL REFERENCES pools.pickup_point (id),
    handover_user_id       BIGINT NOT NULL,
    status                 TEXT NOT NULL CHECK (status IN ('COLLECTING','CLOSED','CANCELLED','DELIVERED')),
    deadline               TIMESTAMPTZ NOT NULL,
    expected_delivery_date DATE NOT NULL,
    created_at             TIMESTAMPTZ NOT NULL,
    closed_at              TIMESTAMPTZ
);
CREATE INDEX pool_status ON pools.pool (status, pickup_point_id);

CREATE TABLE pools.pool_item (
    id                  BIGSERIAL PRIMARY KEY,
    pool_id             BIGINT NOT NULL REFERENCES pools.pool (id),
    product_id          BIGINT NOT NULL,
    name_kk             TEXT NOT NULL,
    name_ru             TEXT NOT NULL,
    unit                TEXT NOT NULL,
    target_qty          NUMERIC(12,3) NOT NULL CHECK (target_qty > 0),
    reserved_qty        NUMERIC(12,3) NOT NULL DEFAULT 0,
    unit_price          NUMERIC(12,2) NOT NULL CHECK (unit_price > 0),
    line_total          NUMERIC(12,2) NOT NULL,
    reserved_amount     NUMERIC(12,2) NOT NULL DEFAULT 0,
    retail_price        NUMERIC(12,2),
    social_discount_pct NUMERIC(5,2) NOT NULL DEFAULT 0 CHECK (social_discount_pct BETWEEN 0 AND 50),
    UNIQUE (pool_id, product_id),
    -- the database itself refuses an over-committed pool (T6)
    CHECK (reserved_qty BETWEEN 0 AND target_qty),
    CHECK (reserved_amount BETWEEN 0 AND line_total)
);

CREATE TABLE pools.participation (
    id           BIGSERIAL PRIMARY KEY,
    pool_id      BIGINT NOT NULL REFERENCES pools.pool (id),
    family_id    BIGINT NOT NULL,
    status       TEXT NOT NULL CHECK (status IN ('AWAITING_PAYMENT','PAID','REFUNDED','CANCELLED','COLLECTED')),
    share_amount NUMERIC(12,2) NOT NULL CHECK (share_amount > 0),
    pay_until    TIMESTAMPTZ NOT NULL,
    pickup_token TEXT NOT NULL UNIQUE,
    created_at   TIMESTAMPTZ NOT NULL
);
CREATE UNIQUE INDEX one_active_participation ON pools.participation (pool_id, family_id)
    WHERE status IN ('AWAITING_PAYMENT','PAID','COLLECTED');
CREATE INDEX participation_family ON pools.participation (family_id);

CREATE TABLE pools.participation_item (
    id               BIGSERIAL PRIMARY KEY,
    participation_id BIGINT NOT NULL REFERENCES pools.participation (id),
    pool_item_id     BIGINT NOT NULL REFERENCES pools.pool_item (id),
    qty              NUMERIC(12,3) NOT NULL CHECK (qty > 0),
    gross_amount     NUMERIC(12,2) NOT NULL,
    discount_amount  NUMERIC(12,2) NOT NULL DEFAULT 0
);
CREATE INDEX participation_item_participation ON pools.participation_item (participation_id);
