CREATE TABLE sharing.surplus_listing (
    id                 BIGSERIAL PRIMARY KEY,
    retailer_id        BIGINT NOT NULL,
    retailer_name      TEXT NOT NULL,
    name               TEXT NOT NULL,
    photo_key          TEXT NOT NULL,
    storage_conditions TEXT NOT NULL,
    qty                INT NOT NULL CHECK (qty > 0),
    taken_qty          INT NOT NULL DEFAULT 0,
    item_weight_kg     NUMERIC(8,3) NOT NULL CHECK (item_weight_kg > 0),
    original_price     NUMERIC(12,2) NOT NULL CHECK (original_price > 0),
    price              NUMERIC(12,2) NOT NULL CHECK (price >= 0 AND price < original_price),
    expires_at         TIMESTAMPTZ NOT NULL,
    pickup_from        TIMESTAMPTZ NOT NULL,
    pickup_to          TIMESTAMPTZ NOT NULL,
    early_access_until TIMESTAMPTZ,
    address            TEXT NOT NULL,
    lat                DOUBLE PRECISION NOT NULL CHECK (lat BETWEEN -90 AND 90),
    lon                DOUBLE PRECISION NOT NULL CHECK (lon BETWEEN -180 AND 180),
    status             TEXT NOT NULL CHECK (status IN ('ACTIVE','ENDED')),
    created_at         TIMESTAMPTZ NOT NULL,
    location           GEOGRAPHY(POINT, 4326) GENERATED ALWAYS AS (ST_SetSRID(ST_MakePoint(lon, lat), 4326)::geography) STORED,
    CHECK (pickup_from < pickup_to AND pickup_to < expires_at),
    CHECK (taken_qty BETWEEN 0 AND qty)
);
CREATE INDEX surplus_listing_location ON sharing.surplus_listing USING GIST (location);
CREATE TABLE sharing.reservation (
    id          BIGSERIAL PRIMARY KEY,
    listing_id  BIGINT NOT NULL REFERENCES sharing.surplus_listing (id),
    family_id   BIGINT NOT NULL,
    qty         INT NOT NULL CHECK (qty > 0),
    free        BOOLEAN NOT NULL,
    pickup_code TEXT NOT NULL UNIQUE,
    status      TEXT NOT NULL CHECK (status IN ('ACTIVE','COLLECTED','EXPIRED','CANCELLED')),
    expires_at  TIMESTAMPTZ NOT NULL,
    created_at  TIMESTAMPTZ NOT NULL
);
CREATE INDEX reservation_family ON sharing.reservation (family_id, status);
CREATE INDEX reservation_listing ON sharing.reservation (listing_id);
