CREATE TABLE users.district (
    id      BIGINT PRIMARY KEY,
    name_kk TEXT NOT NULL,
    name_ru TEXT NOT NULL
);
INSERT INTO users.district (id, name_kk, name_ru) VALUES
    (1, 'Есіл', 'Есиль'), (2, 'Алматы', 'Алматы'), (3, 'Сарыарқа', 'Сарыарка'),
    (4, 'Байқоңыр', 'Байконур'), (5, 'Нұра', 'Нура'), (6, 'Сарайшық', 'Сарайшык');

CREATE TABLE users.app_user (
    id            BIGSERIAL PRIMARY KEY,
    role          TEXT NOT NULL CHECK (role IN ('FAMILY','SUPPLIER','RETAILER','ADMIN')),
    status        TEXT NOT NULL CHECK (status IN ('PENDING','ACTIVE','BLOCKED')),
    display_name  TEXT NOT NULL,
    phone         TEXT UNIQUE,
    email         TEXT UNIQUE,
    password_hash TEXT,
    district_id   BIGINT REFERENCES users.district (id),
    building      TEXT,
    family_size   INT CHECK (family_size > 0),
    social_status TEXT NOT NULL DEFAULT 'NONE' CHECK (social_status IN ('NONE','PENDING','VERIFIED')),
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    CHECK ((role = 'FAMILY' AND phone IS NOT NULL) OR (role <> 'FAMILY' AND email IS NOT NULL AND password_hash IS NOT NULL))
);

CREATE TABLE users.otp_code (
    phone         TEXT PRIMARY KEY,
    code_hash     TEXT,
    sent_at       TIMESTAMPTZ NOT NULL,
    expires_at    TIMESTAMPTZ NOT NULL,
    attempts      INT NOT NULL DEFAULT 0,
    blocked_until TIMESTAMPTZ
);

CREATE TABLE users.social_status_application (
    id           BIGSERIAL PRIMARY KEY,
    user_id      BIGINT NOT NULL REFERENCES users.app_user (id),
    category     TEXT NOT NULL CHECK (category IN ('TSA_RECIPIENT','LARGE_FAMILY')),
    document_key TEXT NOT NULL,
    status       TEXT NOT NULL CHECK (status IN ('PENDING','APPROVED','REJECTED')),
    reason       TEXT,
    reviewed_by  BIGINT REFERENCES users.app_user (id),
    created_at   TIMESTAMPTZ NOT NULL,
    reviewed_at  TIMESTAMPTZ
);
CREATE UNIQUE INDEX one_pending_application ON users.social_status_application (user_id) WHERE status = 'PENDING';
