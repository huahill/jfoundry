package io.huahill.jfoundry.infrastructure.schema;

import org.jspecify.annotations.Nullable;

import java.util.Objects;

/// A single inspectable schema requirement owned by a framework capability.
public record SchemaRequirement(
        String id,
        String capability,
        String version,
        RequirementNecessity necessity,
        SchemaObjectSpec objectSpec,
        String description,
        String impact,
        @Nullable String migrationStepId
) {

    public SchemaRequirement {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("requirement id must not be blank");
        }
        if (capability == null || capability.isBlank()) {
            throw new IllegalArgumentException("capability must not be blank");
        }
        if (version == null || version.isBlank()) {
            throw new IllegalArgumentException("version must not be blank");
        }
        Objects.requireNonNull(necessity, "necessity must not be null");
        Objects.requireNonNull(objectSpec, "objectSpec must not be null");
        if (description == null || description.isBlank()) {
            throw new IllegalArgumentException("description must not be blank");
        }
        if (impact == null || impact.isBlank()) {
            throw new IllegalArgumentException("impact must not be blank");
        }
        if (migrationStepId != null && migrationStepId.isBlank()) {
            migrationStepId = null;
        }
    }
}
