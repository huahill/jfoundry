-- Step V002.3 (MySQL 8.0+): add timeout scan index on jfoundry_workflow_task.
ALTER TABLE jfoundry_workflow_task
    ADD INDEX jfoundry_workflow_task_status_timeout (task_status, timeout_at),
    ALGORITHM=INPLACE, LOCK=NONE;
