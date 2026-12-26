package io.huahill.jfoundry.autoconfigure.idempotency;

import io.huahill.jfoundry.application.idempotency.IdempotencyExecutor;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.Errors;
import org.springframework.validation.Validator;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;
import java.util.regex.Pattern;

/// Spring Boot configuration properties for command idempotency execution and JDBC storage.
///
/// Unknown properties under {@code jfoundry.idempotency.*} fail startup instead of silently
/// falling back to defaults.
@Validated
@ConfigurationProperties(prefix = "jfoundry.idempotency", ignoreUnknownFields = false)
public class IdempotencyProperties implements Validator {

    private static final Pattern TABLE_NAME_PATTERN = Pattern.compile("[A-Za-z_][A-Za-z_0-9]{0,63}");

    private String tableName = "jfoundry_idempotency_record";

    private Duration defaultLease = IdempotencyExecutor.DEFAULT_LEASE;

    private Duration defaultRetention = IdempotencyExecutor.DEFAULT_RETENTION;

    public String getTableName() {
        return tableName;
    }

    public void setTableName(String tableName) {
        this.tableName = tableName;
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
        if (properties.tableName == null || !TABLE_NAME_PATTERN.matcher(properties.tableName).matches()) {
            errors.rejectValue("tableName", "jfoundry.idempotency.table-name.invalid",
                    "table-name must match [A-Za-z_][A-Za-z_0-9]{0,63}");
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
