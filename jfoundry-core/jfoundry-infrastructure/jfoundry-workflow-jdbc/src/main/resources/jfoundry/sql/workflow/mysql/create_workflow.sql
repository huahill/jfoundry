CREATE TABLE jfoundry_workflow (
    id VARCHAR(64) PRIMARY KEY,
    workflow_code VARCHAR(128) NOT NULL,
    workflow_status VARCHAR(32) NOT NULL,
    max_parallelism INTEGER NOT NULL,
    row_version BIGINT NOT NULL,
    round_no INTEGER NOT NULL,
    context_json LONGTEXT NOT NULL,
    decisions_json LONGTEXT NOT NULL,
    created_time DATETIME(6) NOT NULL,
    updated_time DATETIME(6) NOT NULL
);
CREATE INDEX jfoundry_workflow_scan ON jfoundry_workflow (workflow_status, id);

CREATE TABLE jfoundry_workflow_stage (
    id VARCHAR(64) PRIMARY KEY,
    workflow_id VARCHAR(64) NOT NULL,
    parent_stage_id VARCHAR(64),
    stage_key VARCHAR(128) NOT NULL,
    order_num INTEGER NOT NULL,
    execution_mode VARCHAR(32) NOT NULL,
    failure_policy VARCHAR(32) NOT NULL,
    condition_code VARCHAR(128),
    stage_status VARCHAR(32) NOT NULL,
    row_version BIGINT NOT NULL,
    UNIQUE (workflow_id, stage_key),
    FOREIGN KEY (workflow_id) REFERENCES jfoundry_workflow(id),
    FOREIGN KEY (parent_stage_id) REFERENCES jfoundry_workflow_stage(id)
);
CREATE TABLE jfoundry_workflow_task (
    id VARCHAR(64) PRIMARY KEY,
    stage_id VARCHAR(64) NOT NULL,
    task_key VARCHAR(128) NOT NULL,
    order_num INTEGER NOT NULL,
    handler_code VARCHAR(128) NOT NULL,
    condition_code VARCHAR(128),
    payload_json LONGTEXT,
    checkpoint_json LONGTEXT,
    task_status VARCHAR(32) NOT NULL,
    transaction_mode VARCHAR(32) NOT NULL,
    replay_policy VARCHAR(32) NOT NULL,
    max_attempts INTEGER NOT NULL,
    backoff_duration VARCHAR(64) NOT NULL,
    exponential BOOLEAN NOT NULL,
    execution_timeout VARCHAR(64) NOT NULL,
    attempt_count INTEGER NOT NULL,
    lease_until DATETIME(6),
    timeout_at DATETIME(6),
    external_system VARCHAR(128),
    external_task_ref VARCHAR(512),
    cancellation_reason VARCHAR(64),
    UNIQUE (stage_id, task_key),
    FOREIGN KEY (stage_id) REFERENCES jfoundry_workflow_stage(id)
);
CREATE INDEX jfoundry_workflow_task_stage_status ON jfoundry_workflow_task (stage_id, task_status);
CREATE INDEX jfoundry_workflow_task_status_lease ON jfoundry_workflow_task (task_status, lease_until);
CREATE INDEX jfoundry_workflow_task_status_timeout ON jfoundry_workflow_task (task_status, timeout_at);
CREATE TABLE jfoundry_workflow_task_attempt (
    id VARCHAR(64) PRIMARY KEY,
    task_id VARCHAR(64) NOT NULL,
    attempt_no INTEGER NOT NULL,
    worker_id VARCHAR(128) NOT NULL,
    started_at DATETIME(6) NOT NULL,
    finished_at DATETIME(6),
    outcome VARCHAR(32) NOT NULL,
    certainty VARCHAR(32) NOT NULL,
    error_message LONGTEXT,
    UNIQUE (task_id, attempt_no),
    FOREIGN KEY (task_id) REFERENCES jfoundry_workflow_task(id)
);
CREATE TABLE jfoundry_workflow_event (
    id VARCHAR(64) PRIMARY KEY,
    workflow_id VARCHAR(64) NOT NULL,
    event_no BIGINT NOT NULL,
    event_type VARCHAR(32) NOT NULL,
    occurred_at DATETIME(6) NOT NULL,
    round_no INTEGER NOT NULL,
    UNIQUE (workflow_id, event_no),
    FOREIGN KEY (workflow_id) REFERENCES jfoundry_workflow(id)
);
