CREATE TABLE payments.payment (
    id               BIGSERIAL PRIMARY KEY,
    participation_id BIGINT NOT NULL UNIQUE,
    pool_id          BIGINT NOT NULL,
    payer_id         BIGINT NOT NULL,
    amount           NUMERIC(12,2) NOT NULL CHECK (amount > 0),
    status           TEXT NOT NULL CHECK (status IN ('PENDING','PAID','CANCELLED','REFUNDED')),
    provider_ref     TEXT NOT NULL UNIQUE,
    qr_payload       TEXT NOT NULL,
    created_at       TIMESTAMPTZ NOT NULL,
    paid_at          TIMESTAMPTZ,
    refunded_at      TIMESTAMPTZ
);
-- NFR-06: every provider event is accepted once
CREATE TABLE payments.webhook_event (
    idempotency_key TEXT PRIMARY KEY,
    provider_ref    TEXT NOT NULL,
    received_at     TIMESTAMPTZ NOT NULL DEFAULT now()
);
