-- Step V002.1 (MySQL 8.0+): add stage/status lookup index on jfoundry_workflow_task.
ALTER TABLE jfoundry_workflow_task
    ADD INDEX jfoundry_workflow_task_stage_status (stage_id, task_status),
    ALGORITHM=INPLACE, LOCK=NONE;
