package io.huahill.jfoundry.infrastructure.schema;

import org.jspecify.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/// An immutable, individually authorized and postcondition-verified migration unit.
public record MigrationStep(
        String id,
        String capability,
        String version,
        String introducedIn,
        RequirementNecessity necessity,
        MigrationAuthorization authorization,
        List<String> dependsOn,
        List<String> satisfiesRequirementIds,
        Map<String, DialectScript> dialectScripts,
        String manualInstructions
) {

    public MigrationStep {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("step id must not be blank");
        }
        if (capability == null || capability.isBlank()) {
            throw new IllegalArgumentException("capability must not be blank");
        }
        if (version == null || version.isBlank()) {
            throw new IllegalArgumentException("version must not be blank");
        }
        if (introducedIn == null || introducedIn.isBlank()) {
            throw new IllegalArgumentException("introducedIn must not be blank");
        }
        Objects.requireNonNull(necessity, "necessity must not be null");
        Objects.requireNonNull(authorization, "authorization must not be null");
        dependsOn = List.copyOf(Objects.requireNonNull(dependsOn, "dependsOn must not be null"));
        satisfiesRequirementIds = List.copyOf(
                Objects.requireNonNull(satisfiesRequirementIds, "satisfiesRequirementIds must not be null"));
        if (satisfiesRequirementIds.isEmpty()) {
            throw new IllegalArgumentException("MigrationStep must declare at least one postcondition requirement: " + id);
        }
        var normalizedScripts = new LinkedHashMap<String, DialectScript>();
        for (var entry : Objects.requireNonNull(dialectScripts, "dialectScripts must not be null").entrySet()) {
            String key = entry.getKey().trim().toLowerCase(Locale.ROOT);
            normalizedScripts.put(key, Objects.requireNonNull(entry.getValue(), "script must not be null"));
        }
        dialectScripts = Map.copyOf(normalizedScripts);
        if (manualInstructions == null || manualInstructions.isBlank()) {
            throw new IllegalArgumentException("manualInstructions must not be blank");
        }
    }

    /// Resolves the dialect-specific script, falling back to {@code common} when available.
    public Optional<DialectScript> scriptFor(@Nullable String dialectId) {
        if (dialectId == null || dialectId.isBlank()) {
            return Optional.empty();
        }
        String key = dialectId.trim().toLowerCase(Locale.ROOT);
        DialectScript exact = dialectScripts.get(key);
        if (exact != null) {
            return Optional.of(exact);
        }
        return Optional.ofNullable(dialectScripts.get("common"));
    }
}
