package io.huahill.jfoundry.test.archunit;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/// Options of {@link JFoundryRules#hexagonalUnitStructure(HexagonalUnitStructureOptions)}.
/// <p>
/// The rules find their units themselves: every package annotated with jMolecules
/// {@code @Hexagon} in the analyzed classes is one unit. A project only states what cannot be
/// read from the code: where its composition root lives and how wide an application service may
/// grow.
/// <p>
/// Create instances with {@link #builder()}.
public final class HexagonalUnitStructureOptions {

    /// Constructor parameter count recommended as the upper bound for an application service.
    /// A service with more collaborators than this has usually taken over a whole flow.
    public static final int DEFAULT_MAX_CONSTRUCTOR_PARAMETERS = 7;

    private final List<String> compositionRootPackages;
    private final int maxConstructorParameters;

    private HexagonalUnitStructureOptions(Builder builder) {
        this.compositionRootPackages = List.copyOf(builder.compositionRootPackages);
        this.maxConstructorParameters = builder.maxConstructorParameters;
    }

    /// Starts the options with no composition root and the recommended constructor width.
    public static Builder builder() {
        return new Builder();
    }

    List<String> compositionRootPackages() {
        return compositionRootPackages;
    }

    int maxConstructorParameters() {
        return maxConstructorParameters;
    }

    /// Collects the options one decision at a time.
    public static final class Builder {

        private final List<String> compositionRootPackages = new ArrayList<>();
        private int maxConstructorParameters = DEFAULT_MAX_CONSTRUCTOR_PARAMETERS;

        private Builder() {
        }

        /// Declares where the composition root lives, as ArchUnit package identifiers such as
        /// {@code "com.example.app.boot.."}. No class of a unit may then depend on these packages.
        /// Without a declaration, that check is left out. The composition root has to lie outside
        /// every unit, because it wires them.
        /// @param packageIdentifiers ArchUnit package identifiers of the composition root
        /// @return this builder
        /// @throws NullPointerException if the identifiers are null
        /// @throws IllegalArgumentException if an identifier is null or blank
        public Builder compositionRoot(String... packageIdentifiers) {
            Objects.requireNonNull(packageIdentifiers, "Composition root package identifiers must not be null.");
            for (String identifier : packageIdentifiers) {
                if (identifier == null || identifier.isBlank()) {
                    throw new IllegalArgumentException("Composition root package identifiers must not be null or blank.");
                }
                compositionRootPackages.add(identifier.strip());
            }
            return this;
        }

        /// Sets how many constructor parameters an application service may have. Defaults to
        /// {@value #DEFAULT_MAX_CONSTRUCTOR_PARAMETERS}; records are never measured.
        /// @param max the highest accepted constructor parameter count
        /// @return this builder
        /// @throws IllegalArgumentException if the maximum is negative
        public Builder maxConstructorParameters(int max) {
            if (max < 0) {
                throw new IllegalArgumentException("The maximum constructor parameter count must not be negative.");
            }
            maxConstructorParameters = max;
            return this;
        }

        /// Returns the collected options.
        /// @return the options
        public HexagonalUnitStructureOptions build() {
            return new HexagonalUnitStructureOptions(this);
        }
    }
}
