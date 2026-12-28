package io.huahill.jfoundry.infrastructure.schema;

import java.util.Locale;

/// Immutable, checksum-verified SQL script resource packaged with a capability for a database dialect.
public record DialectScript(
        String dialectId,
        String resourcePath,
        String sha256,
        int minimumMajorVersion,
        boolean onlineDdl,
        boolean transactional
) {

    public DialectScript {
        if (dialectId == null || dialectId.isBlank()) {
            throw new IllegalArgumentException("dialectId must not be blank");
        }
        dialectId = dialectId.trim().toLowerCase(Locale.ROOT);
        if (resourcePath == null || resourcePath.isBlank()) {
            throw new IllegalArgumentException("resourcePath must not be blank");
        }
        if (resourcePath.startsWith("db/migration/") || resourcePath.contains("/db/migration/")) {
            throw new IllegalArgumentException("Framework SQL scripts must not live under db/migration: " + resourcePath);
        }
        if (sha256 == null || !sha256.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException("sha256 must be a 64-character lowercase hex digest");
        }
        if (minimumMajorVersion < 0) {
            throw new IllegalArgumentException("minimumMajorVersion must be >= 0");
        }
    }

    /// Returns {@code true} if the target database major version satisfies this script's minimum requirement.
    public boolean supportsDatabaseMajorVersion(int databaseMajorVersion) {
        if (minimumMajorVersion == 0) {
            return true;
        }
        return databaseMajorVersion >= minimumMajorVersion;
    }
}
