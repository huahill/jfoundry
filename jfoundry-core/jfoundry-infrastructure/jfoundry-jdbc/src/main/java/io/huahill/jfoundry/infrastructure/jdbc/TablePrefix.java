package io.huahill.jfoundry.infrastructure.jdbc;

import java.util.regex.Pattern;

/// Validates and resolves SQL table prefixes for framework-owned JDBC tables.
///
/// All framework JDBC stores share the same prefix contract so tables, indexes, constraints, and
/// schema history stay within the 63-character PostgreSQL and 64-character MySQL identifier limits.
public final class TablePrefix {

    /// Default table prefix applied to all framework tables.
    public static final String DEFAULT = "jfoundry_";

    /// Regular expression matching an empty prefix or a valid SQL identifier prefix up to 30 chars.
    public static final String PATTERN = "(?:[A-Za-z_][A-Za-z_0-9]{0,29})?";

    private static final Pattern COMPILED = Pattern.compile(PATTERN);

    private TablePrefix() {
    }

    /// Validates a table prefix and returns it unchanged.
    public static String validate(String prefix) {
        if (prefix == null || !COMPILED.matcher(prefix).matches()) {
            throw new IllegalArgumentException(
                    "Invalid table prefix (must be empty or match [A-Za-z_][A-Za-z_0-9]{0,29}): " + prefix);
        }
        return prefix;
    }

    /// Returns {@code true} if the given prefix satisfies {@link #PATTERN}.
    public static boolean isValid(String prefix) {
        return prefix != null && COMPILED.matcher(prefix).matches();
    }

    /// Resolves a physical table name by prepending the validated prefix to the logical table suffix.
    public static String table(String prefix, String logicalName) {
        String validated = validate(prefix);
        if (logicalName == null || logicalName.isBlank()) {
            throw new IllegalArgumentException("logicalName must not be blank");
        }
        return validated + logicalName;
    }
}
