CREATE SCHEMA IF NOT EXISTS bankdemo;
CREATE TABLE IF NOT EXISTS bankdemo.operations(
	id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
	created_at TIMESTAMP NOT NULL,
	amount DOUBLE PRECISION NOT NULL,
	action VARCHAR(10) NOT NULL,
	currency VARCHAR(3) NOT NULL CHECK (CHAR_LENGTH(currency) = 3),
	sender INTEGER,
	recipient INTEGER,
	bank VARCHAR(30) NOT NULL
);
CREATE TABLE IF NOT EXISTS bankdemo.operations_outbox (
    id              UUID PRIMARY KEY,
    payload         TEXT NOT NULL,
    status          VARCHAR(32) NOT NULL,
    attempts        INT NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMP WITH TIME ZONE NOT NULL,
    created_at      TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    last_error      VARCHAR(64)
);
-- Partial index: keeps polling fast forever by ignoring millions of SENT/FAILED rows
CREATE INDEX IF NOT EXISTS idx_operations_outbox_pending_poll 
ON bankdemo.operations_outbox (status, next_attempt_at);
--CREATE INDEX IF NOT EXISTS idx_operations_outbox_pending_poll
--    ON bankdemo.operations_outbox (next_attempt_at)
--    WHERE status = 'PENDING';

-- Optional partial index: makes periodic cleanup of old SENT rows fast
CREATE INDEX IF NOT EXISTS idx_operations_outbox_sent_cleanup 
ON bankdemo.operations_outbox (status, created_at);
--CREATE INDEX IF NOT EXISTS idx_operations_outbox_sent_cleanup
--    ON bankdemo.operations_outbox (created_at)
--    WHERE status = 'SENT';