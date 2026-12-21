package io.huahill.jfoundry.test.archunit;

import org.jmolecules.ddd.types.Identifier;
import org.jmolecules.ddd.types.ValueObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/// Options of {@link JFoundryRules#hexagonalUnitStructure(HexagonalUnitStructureOptions)}.
/// <p>
/// The rules find their units themselves: every package annotated with jMolecules
/// {@code @Hexagon} in the analyzed classes is one unit. A project only states what cannot be
/// read from the code: composition root, service width and any shared domain values.
/// <p>
/// Create instances with {@link #builder()}.
public final class HexagonalUnitStructureOptions {

    /// Constructor parameter count recommended as the upper bound for an application service.
    /// A service with more collaborators than this has usually taken over a whole flow.
    public static final int DEFAULT_MAX_CONSTRUCTOR_PARAMETERS = 7;

    private final List<String> compositionRootPackages;
    private final int maxConstructorParameters;
    private final Set<String> inboundDomainValues;

    private HexagonalUnitStructureOptions(Builder builder) {
        this.compositionRootPackages = List.copyOf(builder.compositionRootPackages);
        this.maxConstructorParameters = builder.maxConstructorParameters;
        this.inboundDomainValues = Set.copyOf(builder.inboundDomainValues);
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

    Set<String> inboundDomainValues() {
        return inboundDomainValues;
    }

    /// Collects the options one decision at a time.
    public static final class Builder {

        private final List<String> compositionRootPackages = new ArrayList<>();
        private final Set<String> inboundDomainValues = new HashSet<>();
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

        /// Allows inbound contracts to reference these exact values in their own unit's domain.
        /// The default is empty. Driving adapters still cannot depend on these types directly.
        /// @param types stable enums or implementations of jMolecules Identifier or ValueObject
        /// @return this builder
        /// @throws IllegalArgumentException for any other type
        public Builder allowInboundDomainValues(Class<?>... types) {
            for (Class<?> type : types) {
                if (!type.isEnum() && !Identifier.class.isAssignableFrom(type)
                        && !ValueObject.class.isAssignableFrom(type)) {
                    throw new IllegalArgumentException("Expected an identifier, value object or enum: " + type.getName());
                }
                inboundDomainValues.add(type.getName());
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
