-- Step V002.2 (MySQL 8.0+): add lease recovery index on jfoundry_workflow_task.
ALTER TABLE jfoundry_workflow_task
    ADD INDEX jfoundry_workflow_task_status_lease (task_status, lease_until),
    ALGORITHM=INPLACE, LOCK=NONE;
