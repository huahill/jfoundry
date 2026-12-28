package io.huahill.jfoundry.infrastructure.schema;

import io.huahill.jfoundry.infrastructure.jdbc.TablePrefix;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

/// Loads, checksum-verifies, renders, and splits vetted framework SQL resources.
public final class SqlScriptResources {

    private static final Pattern DEFAULT_PREFIX_TOKEN = Pattern.compile("\\bjfoundry_([A-Za-z_0-9]+)\\b");
    private static final Pattern SCOPED_INDEX_TOKEN = Pattern.compile("\\b(idx|uk)_(outbox|inbox|idempotency)_([A-Za-z_0-9]+)\\b");

    private SqlScriptResources() {
    }

    /// Loads a classpath SQL resource and verifies its SHA-256 digest against the declared checksum.
    public static String loadAndVerify(DialectScript script, ClassLoader classLoader) {
        Objects.requireNonNull(script, "script must not be null");
        Objects.requireNonNull(classLoader, "classLoader must not be null");
        String raw = loadRaw(script.resourcePath(), classLoader);
        String actualSha256 = sha256Hex(raw);
        if (!actualSha256.equals(script.sha256())) {
            throw new IllegalStateException(
                    "SQL script checksum mismatch for " + script.resourcePath()
                            + ": expected " + script.sha256() + " but found " + actualSha256);
        }
        return raw;
    }

    /// Loads a raw classpath SQL resource with normalized LF line endings.
    public static String loadRaw(String resourcePath, ClassLoader classLoader) {
        if (resourcePath == null || resourcePath.isBlank()) {
            throw new IllegalArgumentException("resourcePath must not be blank");
        }
        String normalizedPath = resourcePath.startsWith("/") ? resourcePath.substring(1) : resourcePath;
        try (InputStream stream = classLoader.getResourceAsStream(normalizedPath)) {
            if (stream == null) {
                throw new IllegalStateException("Framework SQL resource not found on classpath: " + normalizedPath);
            }
            String content = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            return content.replace("\r\n", "\n");
        } catch (IOException failure) {
            throw new IllegalStateException("Failed to read framework SQL resource: " + normalizedPath, failure);
        }
    }

    /// Computes the lowercase hex SHA-256 digest of a UTF-8 SQL string (LF-normalized).
    public static String sha256Hex(String content) {
        Objects.requireNonNull(content, "content must not be null");
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = content.replace("\r\n", "\n").getBytes(StandardCharsets.UTF_8);
            return HexFormat.of().formatHex(digest.digest(bytes));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 digest unavailable", impossible);
        }
    }

    /// Renders a vetted framework SQL template using the target's validated table prefix.
    ///
    /// When a non-default prefix is used, both {@code jfoundry_*} table/index identifiers and
    /// {@code idx_*} / {@code uk_*} index/constraint identifiers are scoped with the prefix so multiple
    /// prefixes can coexist in the same database schema without name collisions.
    public static String renderForPrefix(String rawSql, String tablePrefix) {
        Objects.requireNonNull(rawSql, "rawSql must not be null");
        String validated = TablePrefix.validate(tablePrefix);
        if (TablePrefix.DEFAULT.equals(validated)) {
            return rawSql;
        }
        String withTables = DEFAULT_PREFIX_TOKEN.matcher(rawSql).replaceAll(validated + "$1");
        return SCOPED_INDEX_TOKEN.matcher(withTables).replaceAll(validated + "$1_$2_$3");
    }

    /// Resolves the physical preferred index or constraint name for a given table prefix.
    public static String resolveScopedName(String defaultName, String tablePrefix) {
        String validated = TablePrefix.validate(tablePrefix);
        if (TablePrefix.DEFAULT.equals(validated)) {
            return defaultName;
        }
        if (defaultName.startsWith(TablePrefix.DEFAULT)) {
            return validated + defaultName.substring(TablePrefix.DEFAULT.length());
        }
        if (SCOPED_INDEX_TOKEN.matcher(defaultName).matches()) {
            return validated + defaultName;
        }
        return validated + defaultName;
    }

    /// Splits a SQL script into executable statements, stripping line comments and blank entries.
    public static List<String> splitStatements(String sql) {
        Objects.requireNonNull(sql, "sql must not be null");
        var statements = new ArrayList<String>();
        var current = new StringBuilder();
        boolean inSingleQuote = false;
        boolean inLineComment = false;
        boolean inBlockComment = false;

        int len = sql.length();
        for (int i = 0; i < len; i++) {
            char c = sql.charAt(i);
            char next = i + 1 < len ? sql.charAt(i + 1) : '\0';

            if (inLineComment) {
                if (c == '\n') {
                    inLineComment = false;
                    current.append('\n');
                }
                continue;
            }
            if (inBlockComment) {
                if (c == '*' && next == '/') {
                    inBlockComment = false;
                    i++;
                }
                continue;
            }
            if (!inSingleQuote) {
                if (c == '-' && next == '-') {
                    inLineComment = true;
                    i++;
                    continue;
                }
                if (c == '/' && next == '*') {
                    inBlockComment = true;
                    i++;
                    continue;
                }
                if (c == ';') {
                    String trimmed = current.toString().trim();
                    if (!trimmed.isEmpty()) {
                        statements.add(trimmed);
                    }
                    current.setLength(0);
                    continue;
                }
            }
            if (c == '\'') {
                if (inSingleQuote && next == '\'') {
                    current.append("''");
                    i++;
                    continue;
                }
                inSingleQuote = !inSingleQuote;
            }
            current.append(c);
        }

        String trailing = current.toString().trim();
        if (!trailing.isEmpty()) {
            statements.add(trailing);
        }
        return List.copyOf(statements);
    }

    /// Quotes an already-validated SQL identifier according to the target dialect.
    public static String quoteIdentifier(String identifier, String dialectId) {
        if (identifier == null || !identifier.matches("[A-Za-z_][A-Za-z_0-9]{0,63}")) {
            throw new IllegalArgumentException("Unsafe SQL identifier: " + identifier);
        }
        return "mysql".equalsIgnoreCase(dialectId)
                ? "`" + identifier + "`"
                : "\"" + identifier + "\"";
    }
}
