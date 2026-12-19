package io.huahill.jfoundry.application.workflow;

import io.huahill.jfoundry.domain.workflow.ContextKey;
import io.huahill.jfoundry.domain.workflow.OutcomeCertainty;
import io.huahill.jfoundry.domain.workflow.WorkflowContext;

import java.time.Duration;
import java.util.Objects;

public sealed interface TaskResult {
    record Success(WorkflowContext outputs) implements TaskResult {
        public Success { Objects.requireNonNull(outputs); }

        public <T> Success output(ContextKey<T> key, T value) {
            return new Success(outputs.with(key, value));
        }
    }

    record Failure(String code, boolean retryable, OutcomeCertainty certainty) implements TaskResult {
        public Failure {
            if (code.isBlank()) throw new IllegalArgumentException("Missing failure code");
            Objects.requireNonNull(certainty);
        }
    }

    record Await(String system, String reference, Duration timeout) implements TaskResult {
        public Await {
            if (system.isBlank() || reference.isBlank() || timeout.isNegative()) {
                throw new IllegalArgumentException("Invalid wait");
            }
        }
    }

    static Success success() { return new Success(WorkflowContext.empty()); }
    static Failure failure(String code) { return new Failure(code, false, OutcomeCertainty.CONFIRMED); }
    static Failure retryableFailure(String code) { return new Failure(code, true, OutcomeCertainty.CONFIRMED); }
    static Await await(String system, String reference, Duration timeout) { return new Await(system, reference, timeout); }
}
