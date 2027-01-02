-- Copyable PostgreSQL schema template for jfoundry_idempotency_record.
-- Applications own their schema migrations; jfoundry does not auto-create tables.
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
