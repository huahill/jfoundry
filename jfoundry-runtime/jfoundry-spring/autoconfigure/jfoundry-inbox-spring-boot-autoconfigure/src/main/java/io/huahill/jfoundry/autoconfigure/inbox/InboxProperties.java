package io.huahill.jfoundry.autoconfigure.inbox;

import io.huahill.jfoundry.infrastructure.jdbc.TablePrefix;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.Errors;
import org.springframework.validation.Validator;
import org.springframework.validation.annotation.Validated;

/// Spring Boot configuration properties for Inbox JDBC storage.
///
/// Unknown properties under {@code jfoundry.inbox.*} fail startup instead of silently falling back
/// to defaults.
@Validated
@ConfigurationProperties(prefix = "jfoundry.inbox", ignoreUnknownFields = false)
public class InboxProperties implements Validator {

    private String tablePrefix = TablePrefix.DEFAULT;

    public String getTablePrefix() {
        return tablePrefix;
    }

    public void setTablePrefix(String tablePrefix) {
        this.tablePrefix = tablePrefix;
    }

    @Override
    public boolean supports(Class<?> clazz) {
        return InboxProperties.class.isAssignableFrom(clazz);
    }

    @Override
    public void validate(Object target, Errors errors) {
        InboxProperties properties = (InboxProperties) target;
        if (!TablePrefix.isValid(properties.tablePrefix)) {
            errors.rejectValue("tablePrefix", "jfoundry.inbox.table-prefix.invalid",
                    "table-prefix must be empty or match [A-Za-z_][A-Za-z_0-9]{0,29}");
        }
    }
}
