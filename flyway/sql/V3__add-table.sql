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
CREATE INDEX IF NOT EXISTS idx_operations_outbox_sent_cleanup 
ON bankdemo.operations_outbox (status, created_at);
-- CREATE INDEX IF NOT EXISTS idx_operations_outbox_pending_poll
--    ON bankdemo.operations_outbox (next_attempt_at)
--    WHERE status = 'PENDING';

-- Optional partial index: makes periodic cleanup of old SENT rows fast
CREATE INDEX IF NOT EXISTS idx_operations_outbox_sent_cleanup 
ON bankdemo.operations_outbox (status, created_at);
-- CREATE INDEX IF NOT EXISTS idx_operations_outbox_sent_cleanup
--    ON bankdemo.operations_outbox (created_at)
--    WHERE status = 'SENT';