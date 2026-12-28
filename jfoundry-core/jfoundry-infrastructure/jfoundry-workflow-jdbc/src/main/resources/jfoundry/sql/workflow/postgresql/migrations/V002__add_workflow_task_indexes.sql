-- Incremental PostgreSQL 14+ online migration V002 for JFoundry Workflow task indexes.
-- Copy into your application migration tool or execute via DBA review.
-- Must run outside a transaction block because CREATE INDEX CONCURRENTLY is non-transactional.
CREATE INDEX CONCURRENTLY jfoundry_workflow_task_stage_status
    ON jfoundry_workflow_task (stage_id, task_status);

CREATE INDEX CONCURRENTLY jfoundry_workflow_task_status_lease
    ON jfoundry_workflow_task (task_status, lease_until);

CREATE INDEX CONCURRENTLY jfoundry_workflow_task_status_timeout
    ON jfoundry_workflow_task (task_status, timeout_at);
