-- Step V002.1 (PostgreSQL 14+, non-transactional): add stage/status lookup index on jfoundry_workflow_task.
CREATE INDEX CONCURRENTLY jfoundry_workflow_task_stage_status
    ON jfoundry_workflow_task (stage_id, task_status);
