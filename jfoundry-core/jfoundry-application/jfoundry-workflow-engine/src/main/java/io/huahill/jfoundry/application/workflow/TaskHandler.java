package io.huahill.jfoundry.application.workflow;

@FunctionalInterface
public interface TaskHandler {
    TaskResult execute(TaskContext context);
}
