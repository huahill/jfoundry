package io.huahill.jfoundry.autoconfigure.schema;

import io.huahill.jfoundry.infrastructure.jdbc.TablePrefix;
import io.huahill.jfoundry.infrastructure.schema.MigrationMode;
import io.huahill.jfoundry.infrastructure.schema.SchemaPolicy;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.Errors;
import org.springframework.validation.Validator;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/// Spring Boot configuration properties for JFoundry framework schema management.
///
/// Unknown properties under {@code jfoundry.schema.*} and invalid policy values fail startup
/// immediately instead of silently falling back to defaults.
@Validated
@ConfigurationProperties(prefix = "jfoundry.schema", ignoreUnknownFields = false)
public class SchemaProperties implements Validator {

    private final Migration migration = new Migration();
    private final Validation validation = new Validation();
    private String tablePrefix = TablePrefix.DEFAULT;
    private Duration lockTimeout = Duration.ofSeconds(30);
    private Duration statementTimeout = Duration.ofSeconds(120);
    private Map<String, CapabilityProperties> capabilities = new LinkedHashMap<>();

    public Migration getMigration() {
        return migration;
    }

    public Validation getValidation() {
        return validation;
    }

    public String getTablePrefix() {
        return tablePrefix;
    }

    public void setTablePrefix(String tablePrefix) {
        this.tablePrefix = tablePrefix;
    }

    public Duration getLockTimeout() {
        return lockTimeout;
    }

    public void setLockTimeout(Duration lockTimeout) {
        this.lockTimeout = lockTimeout;
    }

    public Duration getStatementTimeout() {
        return statementTimeout;
    }

    public void setStatementTimeout(Duration statementTimeout) {
        this.statementTimeout = statementTimeout;
    }

    public Map<String, CapabilityProperties> getCapabilities() {
        return capabilities;
    }

    public void setCapabilities(Map<String, CapabilityProperties> capabilities) {
        this.capabilities = capabilities != null ? capabilities : new LinkedHashMap<>();
    }

    /// Converts validated properties into an immutable {@link SchemaPolicy}.
    public SchemaPolicy toPolicy() {
        MigrationMode globalMode = MigrationMode.parse(migration.getMode());
        boolean globalStrict = validation.isFailOnRecommended();
        var overrides = new LinkedHashMap<String, SchemaPolicy.CapabilityOverride>();
        for (var entry : capabilities.entrySet()) {
            CapabilityProperties cap = entry.getValue();
            MigrationMode capMode = cap.getMigration().getMode() != null
                    ? MigrationMode.parse(cap.getMigration().getMode())
                    : null;
            Boolean capStrict = cap.getValidation().getFailOnRecommended();
            overrides.put(entry.getKey(), new SchemaPolicy.CapabilityOverride(capMode, capStrict));
        }
        return new SchemaPolicy(globalMode, globalStrict, overrides);
    }

    @Override
    public boolean supports(Class<?> clazz) {
        return SchemaProperties.class.isAssignableFrom(clazz);
    }

    @Override
    public void validate(Object target, Errors errors) {
        SchemaProperties props = (SchemaProperties) target;
        if (!TablePrefix.isValid(props.tablePrefix)) {
            errors.rejectValue("tablePrefix", "jfoundry.schema.table-prefix.invalid",
                    "table-prefix must be empty or match [A-Za-z_][A-Za-z_0-9]{0,29}");
        }
        if (props.lockTimeout == null || !props.lockTimeout.isPositive()) {
            errors.rejectValue("lockTimeout", "jfoundry.schema.lock-timeout.invalid",
                    "lock-timeout must be a positive duration");
        }
        if (props.statementTimeout == null || !props.statementTimeout.isPositive()) {
            errors.rejectValue("statementTimeout", "jfoundry.schema.statement-timeout.invalid",
                    "statement-timeout must be a positive duration");
        }
        MigrationMode globalMode = null;
        try {
            globalMode = MigrationMode.parse(props.migration.getMode());
        } catch (IllegalArgumentException ex) {
            errors.rejectValue("migration.mode", "jfoundry.schema.migration.mode.invalid", ex.getMessage());
        }
        if (globalMode != null) {
            try {
                props.toPolicy();
            } catch (IllegalArgumentException ex) {
                errors.reject("jfoundry.schema.policy.invalid", ex.getMessage());
            }
        }
    }

    public static class Migration {
        private String mode = MigrationMode.MANUAL.name();

        public String getMode() {
            return mode;
        }

        public void setMode(String mode) {
            this.mode = mode;
        }
    }

    public static class Validation {
        private boolean failOnRecommended;

        public boolean isFailOnRecommended() {
            return failOnRecommended;
        }

        public void setFailOnRecommended(boolean failOnRecommended) {
            this.failOnRecommended = failOnRecommended;
        }
    }

    public static class CapabilityProperties {
        private final CapabilityMigration migration = new CapabilityMigration();
        private final CapabilityValidation validation = new CapabilityValidation();

        public CapabilityMigration getMigration() {
            return migration;
        }

        public CapabilityValidation getValidation() {
            return validation;
        }
    }

    public static class CapabilityMigration {
        private String mode;

        public String getMode() {
            return mode;
        }

        public void setMode(String mode) {
            this.mode = mode;
        }
    }

    public static class CapabilityValidation {
        private Boolean failOnRecommended;

        public Boolean getFailOnRecommended() {
            return failOnRecommended;
        }

        public void setFailOnRecommended(Boolean failOnRecommended) {
            this.failOnRecommended = failOnRecommended;
        }
    }
}
