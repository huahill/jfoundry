package io.huahill.jfoundry.infrastructure.workflow.quarkus;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

import java.time.Duration;
import java.util.Objects;

/// SmallRye {@code @ConfigMapping} for {@code jfoundry.workflow.*} in Quarkus.
///
/// Unknown or flattened keys under {@code jfoundry.workflow.*} fail startup via SmallRye Config
/// mapping validation instead of silently falling back to defaults.
@ConfigMapping(prefix = "jfoundry.workflow")
public interface QuarkusWorkflowConfig {

    /// Positive lease duration for an executing workflow task attempt.
    @WithDefault("PT60S")
    Duration lease();

    /// Local polling worker configuration under {@code jfoundry.workflow.worker.*}.
    Worker worker();

    interface Worker {

        /// Start a local polling worker after handler registration.
        @WithDefault("false")
        boolean enabled();

        /// Maximum number of concurrent local workflow executions.
        @WithDefault("4")
        int capacity();

        /// Delay between workflow dispatch scans.
        @WithDefault("PT1S")
        Duration interval();
    }

    /// Validates bound workflow configuration values fail-fast at startup.
    static void validate(QuarkusWorkflowConfig config) {
        Objects.requireNonNull(config, "config must not be null");
        Duration lease = config.lease();
        if (lease == null || !lease.isPositive()) {
            throw new IllegalArgumentException("jfoundry.workflow.lease must be a positive duration: " + lease);
        }
        Worker worker = Objects.requireNonNull(config.worker(), "jfoundry.workflow.worker must not be null");
        if (worker.capacity() < 1) {
            throw new IllegalArgumentException(
                    "jfoundry.workflow.worker.capacity must be at least 1: " + worker.capacity());
        }
        Duration interval = worker.interval();
        if (interval == null || interval.toMillis() <= 0) {
            throw new IllegalArgumentException(
                    "jfoundry.workflow.worker.interval must be at least 1ms: " + interval);
        }
    }
}
