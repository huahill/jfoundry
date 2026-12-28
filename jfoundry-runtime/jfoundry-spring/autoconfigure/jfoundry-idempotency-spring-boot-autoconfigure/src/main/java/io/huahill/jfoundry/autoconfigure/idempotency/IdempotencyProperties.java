package io.huahill.jfoundry.autoconfigure.idempotency;

import io.huahill.jfoundry.application.idempotency.IdempotencyExecutor;
import io.huahill.jfoundry.infrastructure.jdbc.TablePrefix;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.Errors;
import org.springframework.validation.Validator;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/// Spring Boot configuration properties for command idempotency execution and JDBC storage.
///
/// Unknown properties under {@code jfoundry.idempotency.*} fail startup instead of silently
/// falling back to defaults.
@Validated
@ConfigurationProperties(prefix = "jfoundry.idempotency", ignoreUnknownFields = false)
public class IdempotencyProperties implements Validator {

    private String tablePrefix = TablePrefix.DEFAULT;

    private Duration defaultLease = IdempotencyExecutor.DEFAULT_LEASE;

    private Duration defaultRetention = IdempotencyExecutor.DEFAULT_RETENTION;

    public String getTablePrefix() {
        return tablePrefix;
    }

    public void setTablePrefix(String tablePrefix) {
        this.tablePrefix = tablePrefix;
    }

    public Duration getDefaultLease() {
        return defaultLease;
    }

    public void setDefaultLease(Duration defaultLease) {
        this.defaultLease = defaultLease;
    }

    public Duration getDefaultRetention() {
        return defaultRetention;
    }

    public void setDefaultRetention(Duration defaultRetention) {
        this.defaultRetention = defaultRetention;
    }

    @Override
    public boolean supports(Class<?> clazz) {
        return IdempotencyProperties.class.isAssignableFrom(clazz);
    }

    @Override
    public void validate(Object target, Errors errors) {
        IdempotencyProperties properties = (IdempotencyProperties) target;
        if (!TablePrefix.isValid(properties.tablePrefix)) {
            errors.rejectValue("tablePrefix", "jfoundry.idempotency.table-prefix.invalid",
                    "table-prefix must be empty or match [A-Za-z_][A-Za-z_0-9]{0,29}");
        }
        if (properties.defaultLease == null || !properties.defaultLease.isPositive()) {
            errors.rejectValue("defaultLease", "jfoundry.idempotency.default-lease.invalid",
                    "default-lease must be a positive duration");
        }
        if (properties.defaultRetention == null || !properties.defaultRetention.isPositive()) {
            errors.rejectValue("defaultRetention", "jfoundry.idempotency.default-retention.invalid",
                    "default-retention must be a positive duration");
        }
    }
}
