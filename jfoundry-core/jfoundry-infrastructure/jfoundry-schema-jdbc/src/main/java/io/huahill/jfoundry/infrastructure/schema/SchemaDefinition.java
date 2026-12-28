package io.huahill.jfoundry.infrastructure.schema;

import org.jspecify.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/// Complete schema contract declared by a single framework storage capability.
public record SchemaDefinition(
        String capability,
        String currentVersion,
        List<SchemaRequirement> requirements,
        List<MigrationStep> steps,
        Map<String, DialectScript> fullCreateScripts
) {

    public SchemaDefinition {
        if (capability == null || capability.isBlank()) {
            throw new IllegalArgumentException("capability must not be blank");
        }
        if (currentVersion == null || currentVersion.isBlank()) {
            throw new IllegalArgumentException("currentVersion must not be blank");
        }
        requirements = List.copyOf(Objects.requireNonNull(requirements, "requirements must not be null"));
        steps = List.copyOf(Objects.requireNonNull(steps, "steps must not be null"));
        var normalizedFull = new LinkedHashMap<String, DialectScript>();
        for (var entry : Objects.requireNonNull(fullCreateScripts, "fullCreateScripts must not be null").entrySet()) {
            normalizedFull.put(entry.getKey().trim().toLowerCase(Locale.ROOT),
                    Objects.requireNonNull(entry.getValue(), "script must not be null"));
        }
        fullCreateScripts = Map.copyOf(normalizedFull);

        var requirementIds = new HashSet<String>();
        for (var req : requirements) {
            if (!capability.equals(req.capability())) {
                throw new IllegalArgumentException("Requirement capability mismatch: " + req.id());
            }
            if (!requirementIds.add(req.id())) {
                throw new IllegalArgumentException("Duplicate requirement id: " + req.id());
            }
        }
        var stepById = new LinkedHashMap<String, MigrationStep>();
        for (var step : steps) {
            if (!capability.equals(step.capability())) {
                throw new IllegalArgumentException("Step capability mismatch: " + step.id());
            }
            if (stepById.put(step.id(), step) != null) {
                throw new IllegalArgumentException("Duplicate migration step id: " + step.id());
            }
            for (String reqId : step.satisfiesRequirementIds()) {
                if (!requirementIds.contains(reqId)) {
                    throw new IllegalArgumentException("Step " + step.id() + " references unknown requirement: " + reqId);
                }
            }
        }
        for (var step : steps) {
            for (String dep : step.dependsOn()) {
                if (!stepById.containsKey(dep)) {
                    throw new IllegalArgumentException("Step " + step.id() + " depends on unknown step: " + dep);
                }
            }
        }
        validateAcyclic(stepById);
    }

    /// Returns steps in topological dependency order (preserving declaration order among independent steps).
    public List<MigrationStep> orderedSteps() {
        var inDegree = new LinkedHashMap<String, Integer>();
        var dependents = new HashMap<String, List<String>>();
        var byId = new LinkedHashMap<String, MigrationStep>();
        for (var step : steps) {
            byId.put(step.id(), step);
            inDegree.put(step.id(), step.dependsOn().size());
            for (String dep : step.dependsOn()) {
                dependents.computeIfAbsent(dep, k -> new ArrayList<>()).add(step.id());
            }
        }
        var queue = new ArrayDeque<String>();
        for (var entry : inDegree.entrySet()) {
            if (entry.getValue() == 0) {
                queue.add(entry.getKey());
            }
        }
        var ordered = new ArrayList<MigrationStep>(steps.size());
        while (!queue.isEmpty()) {
            String current = queue.poll();
            ordered.add(byId.get(current));
            for (String next : dependents.getOrDefault(current, List.of())) {
                int remaining = inDegree.merge(next, -1, Integer::sum);
                if (remaining == 0) {
                    queue.add(next);
                }
            }
        }
        return List.copyOf(ordered);
    }

    /// Resolves the full creation script for an empty database, falling back to {@code common}.
    public Optional<DialectScript> fullCreateScriptFor(@Nullable String dialectId) {
        if (dialectId == null || dialectId.isBlank()) {
            return Optional.empty();
        }
        String key = dialectId.trim().toLowerCase(Locale.ROOT);
        DialectScript exact = fullCreateScripts.get(key);
        return exact != null ? Optional.of(exact) : Optional.ofNullable(fullCreateScripts.get("common"));
    }

    private static void validateAcyclic(Map<String, MigrationStep> steps) {
        var state = new HashMap<String, Integer>();
        for (String id : steps.keySet()) {
            if (state.getOrDefault(id, 0) == 0) {
                dfs(id, steps, state);
            }
        }
    }

    private static void dfs(String id, Map<String, MigrationStep> steps, Map<String, Integer> state) {
        state.put(id, 1);
        for (String dep : steps.get(id).dependsOn()) {
            int depState = state.getOrDefault(dep, 0);
            if (depState == 1) {
                throw new IllegalArgumentException("Cyclic migration dependency involving step: " + id);
            }
            if (depState == 0) {
                dfs(dep, steps, state);
            }
        }
        state.put(id, 2);
    }
}
