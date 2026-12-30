-- Step V002.3 (PostgreSQL 14+, non-transactional): add timeout scan index on jfoundry_workflow_task.
CREATE INDEX CONCURRENTLY jfoundry_workflow_task_status_timeout
    ON jfoundry_workflow_task (task_status, timeout_at);
