CREATE TABLE notifications.notification (
    id         BIGSERIAL PRIMARY KEY,
    user_id    BIGINT NOT NULL,
    type       TEXT NOT NULL,
    text_kk    TEXT NOT NULL,
    text_ru    TEXT NOT NULL,
    ref_id     BIGINT,
    created_at TIMESTAMPTZ NOT NULL,
    read_at    TIMESTAMPTZ
);
CREATE INDEX notification_user ON notifications.notification (user_id, id DESC);
-- Written weekly by forecast/forecast.py (AD-8)
CREATE TABLE analytics.demand_forecast (
    product_id  BIGINT NOT NULL,
    district_id BIGINT NOT NULL,
    week        DATE NOT NULL,
    name_kk     TEXT NOT NULL,
    name_ru     TEXT NOT NULL,
    qty         NUMERIC(12,3) NOT NULL,
    model       TEXT NOT NULL,
    model_mae   NUMERIC(12,3),
    naive_mae   NUMERIC(12,3),
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (product_id, district_id, week)
);
