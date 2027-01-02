-- Additional custom_outbox_message table for OutboxTableNameOverrideTest.
-- Schema mirrors jfoundry_outbox_message (see outbox_message.sql).
CREATE TABLE IF NOT EXISTS custom_outbox_message (
    event_id        VARCHAR(64)   NOT NULL,
    topic           VARCHAR(255)  NOT NULL,
    payload_key     VARCHAR(255),
    payload_type    VARCHAR(500)  NOT NULL,
    payload_json    TEXT          NOT NULL,
    traceparent     VARCHAR(512),
    tracestate      VARCHAR(512),
    aggregate_type   VARCHAR(255),
    aggregate_id     VARCHAR(255),
    aggregate_version BIGINT,
    status          VARCHAR(32)   NOT NULL,
    retry_count     INT           NOT NULL DEFAULT 0,
    error_message   VARCHAR(2000),
    occurred_at     TIMESTAMP     NOT NULL,
    last_attempt_at TIMESTAMP,
    next_retry_at   TIMESTAMP,
    created_at      TIMESTAMP     NOT NULL,
    updated_at      TIMESTAMP     NOT NULL,
    claimed_at      TIMESTAMP,
    claimed_by      VARCHAR(100),
    -- Mirror jfoundry_outbox_message schema, including claim_token.
    claim_token     VARCHAR(36),
    PRIMARY KEY (event_id)
);
CREATE INDEX IF NOT EXISTS idx_custom_outbox_status_retry ON custom_outbox_message (status, next_retry_at);
CREATE INDEX IF NOT EXISTS idx_custom_outbox_claim ON custom_outbox_message (status, claimed_at);
CREATE INDEX IF NOT EXISTS idx_custom_outbox_claim_token ON custom_outbox_message (claim_token);
CREATE INDEX IF NOT EXISTS idx_custom_outbox_aggregate ON custom_outbox_message (aggregate_type, aggregate_id, aggregate_version);

CREATE TABLE IF NOT EXISTS custom_inbox_message (
    id            VARCHAR(64)   NOT NULL,
    message_id    VARCHAR(128)  NOT NULL,
    consumer_name VARCHAR(255)  NOT NULL,
    status        VARCHAR(32)   NOT NULL,
    processed_at  TIMESTAMP,
    created_at    TIMESTAMP     NOT NULL,
    updated_at    TIMESTAMP     NOT NULL,
    claimed_at    TIMESTAMP,
    claim_token   VARCHAR(36),
    error_message VARCHAR(2000),
    PRIMARY KEY (id),
    CONSTRAINT custom_uk_inbox_consumer_message UNIQUE (consumer_name, message_id)
);
CREATE INDEX IF NOT EXISTS custom_idx_inbox_processed_at ON custom_inbox_message (processed_at);
CREATE INDEX IF NOT EXISTS custom_idx_inbox_claim ON custom_inbox_message (status, claimed_at);
