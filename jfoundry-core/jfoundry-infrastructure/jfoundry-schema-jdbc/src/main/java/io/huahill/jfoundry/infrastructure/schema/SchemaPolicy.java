package io.huahill.jfoundry.infrastructure.schema;

import org.jspecify.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/// Two-dimensional schema policy separating DDL execution authority from final verification strictness.
///
/// Per-capability overrides may tighten the global policy (narrower {@link MigrationMode} or stricter
/// {@code failOnRecommended}), but are rejected if they attempt to widen global authority or relax
/// global strictness.
public record SchemaPolicy(
        MigrationMode mode,
        boolean failOnRecommended,
        Map<String, CapabilityOverride> capabilityOverrides
) {

    public SchemaPolicy {
        Objects.requireNonNull(mode, "mode must not be null");
        Objects.requireNonNull(capabilityOverrides, "capabilityOverrides must not be null");
        var validated = new LinkedHashMap<String, CapabilityOverride>();
        for (var entry : capabilityOverrides.entrySet()) {
            String capability = entry.getKey();
            CapabilityOverride override = entry.getValue();
            if (capability == null || capability.isBlank()) {
                throw new IllegalArgumentException("Capability override key must not be blank");
            }
            Objects.requireNonNull(override, "Capability override must not be null for: " + capability);
            if (override.mode() != null && !override.mode().isAtMostAsPermissiveAs(mode)) {
                throw new IllegalArgumentException(
                        "Capability override for '" + capability + "' cannot widen global migration mode "
                                + mode + " to " + override.mode());
            }
            if (override.failOnRecommended() != null && failOnRecommended && !override.failOnRecommended()) {
                throw new IllegalArgumentException(
                        "Capability override for '" + capability
                                + "' cannot relax global fail-on-recommended=true to false");
            }
            validated.put(capability, override);
        }
        capabilityOverrides = Map.copyOf(validated);
    }

    /// Returns the safe default policy: {@link MigrationMode#MANUAL} with {@code failOnRecommended=false}.
    public static SchemaPolicy defaults() {
        return new SchemaPolicy(MigrationMode.MANUAL, false, Map.of());
    }

    /// Creates a global policy without per-capability overrides.
    public static SchemaPolicy of(MigrationMode mode, boolean failOnRecommended) {
        return new SchemaPolicy(mode, failOnRecommended, Map.of());
    }

    /// Resolves the effective policy for a capability, applying any tightening override.
    public EffectivePolicy forCapability(String capability) {
        Objects.requireNonNull(capability, "capability must not be null");
        CapabilityOverride override = capabilityOverrides.get(capability);
        if (override == null) {
            return new EffectivePolicy(mode, failOnRecommended);
        }
        MigrationMode effectiveMode = override.mode() != null ? override.mode() : mode;
        boolean effectiveStrict = override.failOnRecommended() != null
                ? override.failOnRecommended()
                : failOnRecommended;
        return new EffectivePolicy(effectiveMode, effectiveStrict);
    }

    /// Optional per-capability tightening override.
    public record CapabilityOverride(@Nullable MigrationMode mode, @Nullable Boolean failOnRecommended) {
    }

    /// Effective policy resolved for a single capability.
    public record EffectivePolicy(MigrationMode mode, boolean failOnRecommended) {
        public EffectivePolicy {
            Objects.requireNonNull(mode, "mode must not be null");
        }
    }
}
