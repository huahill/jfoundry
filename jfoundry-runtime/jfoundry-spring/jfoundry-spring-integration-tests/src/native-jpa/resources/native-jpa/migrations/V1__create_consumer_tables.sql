CREATE TABLE native_order (id VARCHAR(64) PRIMARY KEY);

CREATE TABLE jfoundry_outbox_message (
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
    -- PENDING / DISPATCHING / PUBLISHED / FAILED / DEAD_LETTERED
    status          VARCHAR(32)   NOT NULL,
    retry_count     INT           NOT NULL DEFAULT 0,
    error_message   VARCHAR(2000),
    occurred_at     TIMESTAMP     NOT NULL,
    last_attempt_at TIMESTAMP,
    next_retry_at   TIMESTAMP,
    created_at      TIMESTAMP     NOT NULL,
    updated_at      TIMESTAMP     NOT NULL,
    -- Atomic claim columns used by dispatchers while records are DISPATCHING.
    claimed_at      TIMESTAMP,
    claimed_by      VARCHAR(100),
    -- Unique token generated per claim batch; read-back matches this token
    -- exactly so stale DISPATCHING records from previous batches are excluded.
    claim_token     VARCHAR(36),
    PRIMARY KEY (event_id)
);
CREATE INDEX idx_outbox_status_retry ON jfoundry_outbox_message (status, next_retry_at);
-- Composite index for dispatcher claim predicates.
CREATE INDEX idx_outbox_claim ON jfoundry_outbox_message (status, claimed_at);
CREATE INDEX idx_outbox_cleanup ON jfoundry_outbox_message (status, occurred_at, event_id);
-- Lookup records claimed by the current claim batch.
CREATE INDEX idx_outbox_claim_token ON jfoundry_outbox_message (claim_token);
CREATE INDEX idx_outbox_aggregate ON jfoundry_outbox_message (aggregate_type, aggregate_id, aggregate_version);

CREATE TABLE jfoundry_inbox_message (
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
    CONSTRAINT uk_inbox_consumer_message UNIQUE (consumer_name, message_id)
);
CREATE INDEX idx_inbox_processed_at ON jfoundry_inbox_message (processed_at);
CREATE INDEX idx_inbox_claim ON jfoundry_inbox_message (status, claimed_at);

CREATE TABLE jfoundry_idempotency_record (
    id               VARCHAR(64)   NOT NULL,
    scope            VARCHAR(128)  NOT NULL,
    idempotency_key  VARCHAR(128)  NOT NULL,
    fingerprint      VARCHAR(128)  NOT NULL,
    status           VARCHAR(32)   NOT NULL,
    claim_token      VARCHAR(64),
    result_payload   TEXT,
    result_type      VARCHAR(255),
    error_code       VARCHAR(128),
    error_message    VARCHAR(2000),
    created_at       TIMESTAMP(6)  NOT NULL,
    updated_at       TIMESTAMP(6)  NOT NULL,
    lease_expires_at TIMESTAMP(6),
    expires_at       TIMESTAMP(6),
    PRIMARY KEY (id),
    CONSTRAINT uk_idempotency_scope_key UNIQUE (scope, idempotency_key)
);
CREATE INDEX idx_idempotency_expires_at ON jfoundry_idempotency_record (status, expires_at);
CREATE INDEX idx_idempotency_lease ON jfoundry_idempotency_record (status, lease_expires_at);
