package io.huahill.jfoundry.domain.workflow;

public enum TaskStatus {
    WAITING, RUNNING, WAITING_ASYNC, RETRY_WAIT, SUCCEEDED, FAILED, TIMED_OUT, SKIPPED, CANCELLED;

    public boolean active() { return this == RUNNING || this == WAITING_ASYNC; }
    public boolean pending() { return this == WAITING || this == RETRY_WAIT; }
    public boolean failed() { return this == FAILED || this == TIMED_OUT; }
}
