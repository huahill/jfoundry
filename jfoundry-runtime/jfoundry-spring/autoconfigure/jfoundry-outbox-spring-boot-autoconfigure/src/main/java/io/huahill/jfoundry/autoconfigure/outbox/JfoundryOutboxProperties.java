package io.huahill.jfoundry.autoconfigure.outbox;

import io.huahill.jfoundry.infrastructure.jdbc.TablePrefix;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.Errors;
import org.springframework.validation.Validator;
import org.springframework.validation.annotation.Validated;

/// Outbox configuration.
///
/// Prefix: `jfoundry.outbox`.
///
/// The store resolves the physical table as `<tablePrefix>outbox_event`.
@Validated
@ConfigurationProperties(prefix = "jfoundry.outbox")
public class JfoundryOutboxProperties implements Validator {

    /// SQL table prefix for the framework Outbox table. Defaults to `jfoundry_`, resolving to
    /// `jfoundry_outbox_event`.
    private String tablePrefix = TablePrefix.DEFAULT;

    public String getTablePrefix() {
        return tablePrefix;
    }

    public void setTablePrefix(String tablePrefix) {
        this.tablePrefix = tablePrefix;
    }

    @Override
    public boolean supports(Class<?> clazz) {
        return JfoundryOutboxProperties.class.isAssignableFrom(clazz);
    }

    @Override
    public void validate(Object target, Errors errors) {
        JfoundryOutboxProperties properties = (JfoundryOutboxProperties) target;
        if (!TablePrefix.isValid(properties.tablePrefix)) {
            errors.rejectValue("tablePrefix", "jfoundry.outbox.table-prefix.invalid",
                    "table-prefix must be empty or match [A-Za-z_][A-Za-z_0-9]{0,29}");
        }
    }
}
