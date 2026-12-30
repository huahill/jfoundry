-- Step V002.2 (PostgreSQL 14+, non-transactional): add lease recovery index on jfoundry_workflow_task.
CREATE INDEX CONCURRENTLY jfoundry_workflow_task_status_lease
    ON jfoundry_workflow_task (task_status, lease_until);
