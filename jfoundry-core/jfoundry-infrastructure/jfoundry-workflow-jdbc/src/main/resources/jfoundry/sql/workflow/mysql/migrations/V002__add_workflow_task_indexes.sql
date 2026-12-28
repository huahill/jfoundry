-- Incremental MySQL 8.0+ online migration V002 for JFoundry Workflow task indexes.
-- Copy into your application migration tool or execute via DBA review.
-- Uses ALGORITHM=INPLACE, LOCK=NONE to avoid blocking concurrent writes on InnoDB.
ALTER TABLE jfoundry_workflow_task
    ADD INDEX jfoundry_workflow_task_stage_status (stage_id, task_status),
    ALGORITHM=INPLACE, LOCK=NONE;

ALTER TABLE jfoundry_workflow_task
    ADD INDEX jfoundry_workflow_task_status_lease (task_status, lease_until),
    ALGORITHM=INPLACE, LOCK=NONE;

ALTER TABLE jfoundry_workflow_task
    ADD INDEX jfoundry_workflow_task_status_timeout (task_status, timeout_at),
    ALGORITHM=INPLACE, LOCK=NONE;
