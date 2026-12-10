CREATE TABLE city_idempotency (
    principal_id VARCHAR(200) NOT NULL,
    operation VARCHAR(80) NOT NULL,
    operation_key UUID NOT NULL,
    request_fingerprint CHAR(64) NOT NULL,
    state VARCHAR(16) NOT NULL CHECK (state IN ('IN_PROGRESS', 'COMPLETED')),
    city_id INTEGER,
    response_name VARCHAR(100),
    response_address VARCHAR(150),
    response_time_zone INTEGER,
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    expires_at TIMESTAMPTZ NOT NULL DEFAULT (clock_timestamp() + INTERVAL '24 hours'),
    PRIMARY KEY (principal_id, operation, operation_key),
    CHECK ((state = 'IN_PROGRESS' AND city_id IS NULL AND response_name IS NULL
            AND response_address IS NULL AND response_time_zone IS NULL)
        OR (state = 'COMPLETED' AND city_id IS NOT NULL AND response_name IS NOT NULL
            AND response_address IS NOT NULL AND response_time_zone IS NOT NULL))
);

-- Снимок ответа сохраняется независимо от будущих изменений/удаления города.
-- Истёкший ключ отклоняется с 410, не освобождается автоматически для нового эффекта.
CREATE INDEX idx_city_idempotency_expiry ON city_idempotency(expires_at);
