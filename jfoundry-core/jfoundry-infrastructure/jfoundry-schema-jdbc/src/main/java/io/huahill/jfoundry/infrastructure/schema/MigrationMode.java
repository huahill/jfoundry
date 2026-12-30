package io.huahill.jfoundry.infrastructure.schema;

import java.util.Locale;
import java.util.Objects;

/// Consumer-granted DDL execution mode. Does not control whether final verification runs.
public enum MigrationMode {
    /// Read-only inspection only; never executes DDL or creates history tables.
    MANUAL(0),
    /// Automatically executes only {@link MigrationAuthorization#SAFE} steps whose preconditions pass.
    AUTO_SAFE(1),
    /// Automatically executes {@link MigrationAuthorization#SAFE} and {@link MigrationAuthorization#EXPLICIT} steps.
    AUTO(2);

    private final int permissiveness;

    MigrationMode(int permissiveness) {
        this.permissiveness = permissiveness;
    }

    /// Returns {@code true} if this mode authorizes automatic execution of the given step tier.
    public boolean permits(MigrationAuthorization authorization) {
        Objects.requireNonNull(authorization, "authorization must not be null");
        return switch (this) {
            case MANUAL -> false;
            case AUTO_SAFE -> authorization == MigrationAuthorization.SAFE;
            case AUTO -> authorization == MigrationAuthorization.SAFE
                    || authorization == MigrationAuthorization.EXPLICIT;
        };
    }

    /// Returns {@code true} if this mode grants equal or narrower DDL permissions than {@code global}.
    public boolean isAtMostAsPermissiveAs(MigrationMode global) {
        Objects.requireNonNull(global, "global must not be null");
        return this.permissiveness <= global.permissiveness;
    }

    /// Parses a mode name strictly, rejecting unknown or blank values.
    public static MigrationMode parse(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("Schema migration mode must not be blank");
        }
        String normalized = raw.trim().toUpperCase(Locale.ROOT).replace('-', '_');
        return switch (normalized) {
            case "MANUAL" -> MANUAL;
            case "AUTO_SAFE" -> AUTO_SAFE;
            case "AUTO" -> AUTO;
            default -> throw new IllegalArgumentException(
                    "Unknown schema migration mode (expected MANUAL, AUTO_SAFE, or AUTO): " + raw);
        };
    }
}
