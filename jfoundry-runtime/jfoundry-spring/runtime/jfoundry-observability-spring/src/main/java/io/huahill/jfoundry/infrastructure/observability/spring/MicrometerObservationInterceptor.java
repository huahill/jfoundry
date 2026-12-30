package io.huahill.jfoundry.infrastructure.observability.spring;

import org.aopalliance.intercept.MethodInterceptor;

import java.util.Objects;

/// Spring AOP interceptor that observes JFoundry framework operations.
public final class MicrometerObservationInterceptor implements MethodInterceptor {

    private final MicrometerJFoundryObservability observability;

    public MicrometerObservationInterceptor(MicrometerJFoundryObservability observability) {
        this.observability = Objects.requireNonNull(observability, "observability must not be null");
    }

    @Override
    public Object invoke(org.aopalliance.intercept.MethodInvocation invocation) throws Throwable {
        String operation = operationFor(invocation.getMethod().getName());
        return observability.observe(operation, result -> outcome(operation, result), invocation::proceed);
    }

    private static String operationFor(String methodName) {
        return switch (methodName) {
            case "append" -> MicrometerJFoundryObservability.OUTBOX_PERSIST;
            case "dispatch" -> MicrometerJFoundryObservability.OUTBOX_DISPATCH;
            case "executeOnce" -> MicrometerJFoundryObservability.INBOX_PROCESS;
            case "execute" -> MicrometerJFoundryObservability.LOCK_ACQUIRE;
            case "find", "requireCurrent" -> MicrometerJFoundryObservability.WORKFLOW_STORE_FIND;
            case "lock" -> MicrometerJFoundryObservability.WORKFLOW_STORE_LOCK;
            case "candidates" -> MicrometerJFoundryObservability.WORKFLOW_STORE_CANDIDATES;
            case "insert" -> MicrometerJFoundryObservability.WORKFLOW_STORE_INSERT;
            case "update" -> MicrometerJFoundryObservability.WORKFLOW_STORE_UPDATE;
            default -> throw new IllegalStateException("Unsupported JFoundry observation method: " + methodName);
        };
    }

    private static String outcome(String operation, Object result) {
        return switch (operation) {
            case MicrometerJFoundryObservability.INBOX_PROCESS ->
                    MicrometerJFoundryObservability.inboxOutcome((io.huahill.jfoundry.application.inbox.InboxExecutionResult) result);
            default -> MicrometerJFoundryObservability.SUCCESS;
        };
    }
}
