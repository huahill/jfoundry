package io.huahill.jfoundry.autoconfigure.workflow;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.Errors;
import org.springframework.validation.Validator;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;
import java.util.regex.Pattern;

/// Spring Boot configuration properties for embedded workflow execution.
///
/// Unknown properties under {@code jfoundry.workflow.*} fail startup instead of silently
/// falling back to defaults.
@Validated
@ConfigurationProperties(prefix = "jfoundry.workflow", ignoreUnknownFields = false)
public class WorkflowProperties implements Validator {

    private static final Pattern TABLE_PREFIX_PATTERN = Pattern.compile("(?:[A-Za-z_][A-Za-z_0-9]{0,29})?");

    private String tablePrefix = "jfoundry_";

    private Duration lease = Duration.ofSeconds(60);

    private final Worker worker = new Worker();

    public String getTablePrefix() {
        return tablePrefix;
    }

    public void setTablePrefix(String tablePrefix) {
        this.tablePrefix = tablePrefix;
    }

    public Duration getLease() {
        return lease;
    }

    public void setLease(Duration lease) {
        this.lease = lease;
    }

    public Worker getWorker() {
        return worker;
    }

    @Override
    public boolean supports(Class<?> clazz) {
        return WorkflowProperties.class.isAssignableFrom(clazz);
    }

    @Override
    public void validate(Object target, Errors errors) {
        WorkflowProperties properties = (WorkflowProperties) target;
        if (properties.tablePrefix == null || !TABLE_PREFIX_PATTERN.matcher(properties.tablePrefix).matches()) {
            errors.rejectValue("tablePrefix", "jfoundry.workflow.table-prefix.invalid",
                    "table-prefix must be empty or match [A-Za-z_][A-Za-z_0-9]{0,29}");
        }
        if (properties.lease == null || !properties.lease.isPositive()) {
            errors.rejectValue("lease", "jfoundry.workflow.lease.invalid",
                    "lease must be a positive duration");
        }
        if (properties.worker.capacity < 1) {
            errors.rejectValue("worker.capacity", "jfoundry.workflow.worker.capacity.invalid",
                    "worker.capacity must be at least 1");
        }
        if (properties.worker.interval == null || properties.worker.interval.toMillis() <= 0) {
            errors.rejectValue("worker.interval", "jfoundry.workflow.worker.interval.invalid",
                    "worker.interval must be at least 1ms");
        }
    }

    /// Local polling worker settings under {@code jfoundry.workflow.worker.*}.
    public static class Worker {

        private boolean enabled;

        private int capacity = 4;

        private Duration interval = Duration.ofSeconds(1);

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public int getCapacity() {
            return capacity;
        }

        public void setCapacity(int capacity) {
            this.capacity = capacity;
        }

        public Duration getInterval() {
            return interval;
        }

        public void setInterval(Duration interval) {
            this.interval = interval;
        }
    }
}
