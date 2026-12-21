package io.huahill.jfoundry.test.archunit;

import com.tngtech.archunit.junit.ArchTests;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.CompositeArchRule;
import org.jmolecules.archunit.ArchitecturalUnitResolver;
import org.jmolecules.archunit.HexagonalVerificationOptions;
import org.jmolecules.archunit.JMoleculesArchitectureRules;
import org.jmolecules.archunit.OnionVerificationOptions;

import java.util.Objects;

/// Aggregated entrypoint for jfoundry architecture rules.
/// <p>
/// Recommended application-side usage:
/// <pre>
/// import com.tngtech.archunit.junit.AnalyzeClasses;
/// import com.tngtech.archunit.junit.ArchTest;
/// import com.tngtech.archunit.junit.ArchTests;
/// import io.huahill.jfoundry.test.archunit.JFoundryRules;
///
/// &#64;AnalyzeClasses(packages = "com.mysoft.ci")
/// class CiArchitectureTest {
///     &#64;ArchTest
///     ArchTests hexagonalRules = JFoundryRules.hexagonal();
///
///     &#64;ArchTest
///     ArchTests jmoleculesDddRules = JFoundryRules.jmoleculesDdd();
///
///     &#64;ArchTest
///     ArchTests cqrsRules = JFoundryRules.cqrs();
/// }
/// </pre>
/// <p>
/// {@link #hexagonal()}, {@link #onionSimple()}, and {@link #onionClassical()} return JFoundry
/// baseline guard rules plus one primary architecture style rule set.
/// {@link #jmoleculesDdd()} returns selected official jMolecules DDD rules.
/// {@link #cqrs()} returns optional CQRS rules;
/// {@link #aggregateRepositoryConventions()} returns optional aggregate repository boundary conventions.
/// {@link #hexagonalUnitStructure(HexagonalUnitStructureOptions)} returns optional rules about the inside
/// of a {@code @Hexagon} unit for projects choosing port-only access and an explicit inbound vocabulary.
/// <p>
/// The native jMolecules rules inside {@link #hexagonal()}, {@link #onionSimple()}, and {@link #onionClassical()}
/// verify architectural units such as jMolecules {@code @Module} packages individually, with the jMolecules defaults
/// for references between units: Onion units expose and are only referenced by their infrastructure ring, and
/// Hexagonal units expose primary adapters and are only referenced by secondary adapters. Projects that need other
/// defaults can combine the corresponding guards entrypoint with an options overload. Those overloads
/// apply default role rules over the entire analysis scope and configure unit boundaries separately.
/// Their options never narrow the role rules or change the default depth and stereotype lookup.
/// Cross-unit references must satisfy both checks; in particular, a secondary adapter referencing a
/// primary port is rejected by the whole-scope role rules, even across units.
public final class JFoundryRules {

    private JFoundryRules() {
    }

    /// Hexagonal Architecture / Ports and Adapters rules.
    /// <p>
    /// Includes JFoundry baseline guard rules, native jMolecules Hexagonal rules, and the
    /// Hexagonal/Onion mutual-exclusion rule.
    public static ArchTests hexagonal() {
        return ArchTests.in(JFoundryRuleSets.Hexagonal.class);
    }

    /// JFoundry baseline, Hexagonal declaration, and global style mutual-exclusion guards.
    /// Combine with {@link #hexagonal(HexagonalVerificationOptions)} for separate unit boundaries.
    public static ArchTests hexagonalGuards() {
        return ArchTests.in(JFoundryRuleSets.HexagonalGuards.class);
    }
    /// Default Hexagonal role rules over the whole analysis scope, plus configurable unit boundaries.
    /// The options affect only unit boundaries; role rules retain default depth and stereotype lookup.
    /// A boundary scope exclusion does not exempt a type from role checks. Cross-unit secondary-adapter
    /// references to primary ports remain role violations; application referrers need an explicit unit
    /// declaration or boundary option permitting them.
    /// @param unitBoundaryOptions options for the unit boundary check only
    /// @return the composite role and unit boundary rule
    /// @throws NullPointerException if the options are null
    public static ArchRule hexagonal(HexagonalVerificationOptions unitBoundaryOptions) {
        Objects.requireNonNull(unitBoundaryOptions, "Unit boundary options must not be null.");
        return CompositeArchRule.of(JMoleculesArchitectureRules.ensureHexagonal(
                HexagonalVerificationOptions.defaults().withUnitResolver(ArchitecturalUnitResolver.none())))
                .and(JMoleculesArchitectureRules.ensureHexagonalUnitBoundaries(unitBoundaryOptions));
    }
    /// Recommended implementation conventions for Hexagonal Architecture / Ports and Adapters.
    /// <p>
    /// This entrypoint adds type-shape, package-name, and adapter-isolation conventions that are
    /// outside the native jMolecules role dependency rules.
    public static ArchTests hexagonalConventions() {
        return ArchTests.in(HexagonalConventionRules.class);
    }

    /// Strict Hexagonal Architecture rules.
    /// <p>
    /// Includes the dependency rules from {@link #hexagonal()} and the JFoundry recommended
    /// implementation conventions from {@link #hexagonalConventions()}.
    /// Equivalent to {@link #hexagonalStrictGuards()} plus the native jMolecules style rule.
    /// Unit-aware projects can replace that style rule with {@link #hexagonal(HexagonalVerificationOptions)}.
    public static ArchTests hexagonalStrict() {
        return ArchTests.in(JFoundryRuleSets.HexagonalStrict.class);
    }

    /// Hexagonal guards plus the recommended implementation conventions, without the native style rule.
    public static ArchTests hexagonalStrictGuards() {
        return ArchTests.in(JFoundryRuleSets.HexagonalStrictGuards.class);
    }
    /// Verifies that Hexagonal adapters use one selected primary/secondary package vocabulary.
    /// <p>
    /// This is an opt-in project convention, not a universal Hexagonal Architecture rule.
    public static ArchRule hexagonalAdapterPackageConvention(
            HexagonalAdapterPackageConvention convention) {
        return HexagonalConventionRules.adapterPackageConvention(
                Objects.requireNonNull(convention, "Hexagonal adapter package convention must not be null."));
    }

    /// Unit-internal structure of every jMolecules {@code @Hexagon} unit in the analysis scope.
    /// <p>
    /// This opt-in rule combines port-only access with a contract-owned vocabulary by default.
    /// jMolecules role rules only see types that carry a role, so this rule reads package
    /// locations instead and checks, for each unit:
    /// <ul>
    ///   <li>driving adapters name only what the unit's inbound contract exposes: its inbound ports,
    ///       the read models they reach, and the failure vocabulary;</li>
    ///   <li>within analyzed units the inbound contract can name contract types and explicitly shared
    ///       domain values from its own unit, including in method bodies;</li>
    ///   <li>every application-core package declares {@code @Application}, because a role declared
    ///       on a package does not reach its sub-packages;</li>
    ///   <li>application services stay within the configured constructor width;</li>
    ///   <li>no class of a unit depends on the composition root, once one is declared.</li>
    /// </ul>
    /// Each part fails instead of passing when it finds nothing to check, so a scope without a
    /// unit, a driving adapter, or an inbound contract does not pass for nothing. Analyze the unit
    /// root packages together with their {@code package-info}. Package cycles inside a unit and
    /// the collaboration between its capabilities are project decisions and stay in project rules.
    /// @param options the project decisions the code does not show
    /// @return the composite unit structure rule
    /// @throws NullPointerException if the options are null
    public static ArchRule hexagonalUnitStructure(HexagonalUnitStructureOptions options) {
        return HexagonalUnitStructureRules.all(
                Objects.requireNonNull(options, "Hexagonal unit structure options must not be null."));
    }

    /// Simplified Onion Architecture rules.
    /// <p>
    /// Includes JFoundry baseline guard rules, native jMolecules Onion Simple rules, and the
    /// Hexagonal/Onion mutual-exclusion rule.
    public static ArchTests onionSimple() {
        return ArchTests.in(JFoundryRuleSets.OnionSimple.class);
    }

    /// JFoundry baseline, Onion Simple declaration, and global style mutual-exclusion guards.
    /// Combine with {@link #onionSimple(OnionVerificationOptions)} for separate unit boundaries.
    public static ArchTests onionSimpleGuards() {
        return ArchTests.in(JFoundryRuleSets.OnionSimpleGuards.class);
    }
    /// Default Onion Simple role rules over the whole analysis scope, plus configurable unit boundaries.
    /// The options affect only unit boundaries; role rules retain their default stereotype lookup.
    /// A boundary scope exclusion does not exempt a type from role checks.
    /// @param unitBoundaryOptions options for the unit boundary check only
    /// @return the composite role and unit boundary rule
    /// @throws NullPointerException if the options are null
    public static ArchRule onionSimple(OnionVerificationOptions unitBoundaryOptions) {
        Objects.requireNonNull(unitBoundaryOptions, "Unit boundary options must not be null.");
        return CompositeArchRule.of(JMoleculesArchitectureRules.ensureOnionSimple(
                OnionVerificationOptions.defaults().withUnitResolver(ArchitecturalUnitResolver.none())))
                .and(JMoleculesArchitectureRules.ensureOnionSimpleUnitBoundaries(unitBoundaryOptions));
    }
    /// Classical Onion Architecture rules.
    /// <p>
    /// Includes JFoundry baseline guard rules, native jMolecules Onion Classical rules, and the
    /// Hexagonal/Onion mutual-exclusion rule.
    public static ArchTests onionClassical() {
        return ArchTests.in(JFoundryRuleSets.OnionClassical.class);
    }

    /// JFoundry baseline, Onion Classical declaration, and global style mutual-exclusion guards.
    /// Combine with {@link #onionClassical(OnionVerificationOptions)} for separate unit boundaries.
    public static ArchTests onionClassicalGuards() {
        return ArchTests.in(JFoundryRuleSets.OnionClassicalGuards.class);
    }
    /// Default Onion Classical role rules over the whole analysis scope, plus configurable unit boundaries.
    /// The options affect only unit boundaries; role rules retain their default stereotype lookup.
    /// A boundary scope exclusion does not exempt a type from role checks.
    /// @param unitBoundaryOptions options for the unit boundary check only
    /// @return the composite role and unit boundary rule
    /// @throws NullPointerException if the options are null
    public static ArchRule onionClassical(OnionVerificationOptions unitBoundaryOptions) {
        Objects.requireNonNull(unitBoundaryOptions, "Unit boundary options must not be null.");
        return CompositeArchRule.of(JMoleculesArchitectureRules.ensureOnionClassical(
                OnionVerificationOptions.defaults().withUnitResolver(ArchitecturalUnitResolver.none())))
                .and(JMoleculesArchitectureRules.ensureOnionClassicalUnitBoundaries(unitBoundaryOptions));
    }
    /// Mutual-exclusion rule for Hexagonal and Onion as primary architecture styles.
    public static ArchRule noMixedHexagonalAndOnion() {
        return ArchitectureStyleRules.hexagonal_and_onion_must_not_be_mixed;
    }

    /// CQRS rules.
    /// <p>
    /// jMolecules currently does not provide an independent CQRS ArchUnit rule set, so JFoundry
    /// provides this lightweight constraint entrypoint. These rules are not included in the primary
    /// architecture style rules by default; applications must opt in explicitly.
    public static ArchTests cqrs() {
        return ArchTests.in(CqrsRules.class);
    }

    /// Aggregate Repository convention rules.
    /// <p>
    /// This rule group is not included in the primary architecture style entrypoints by default.
    /// Applications should opt in explicitly when they are ready to guard aggregate repositories
    /// against generic query conditions, paging APIs, and persistence service or mapper APIs.
    public static ArchTests aggregateRepositoryConventions() {
        return ArchTests.in(AggregateRepositoryConventionRules.class);
    }

    /// Selected official jMolecules DDD rules.
    /// <p>
    /// Source: {@code org.jmolecules.integrations:jmolecules-archunit}.
    /// <p>
    /// Selected stable native jMolecules rules:
    /// <ul>
    ///   <li>{@code JMoleculesDddRules.aggregateReferencesShouldBeViaIdOrAssociation()} —
    ///       aggregates may reference each other only through IDs or associations, avoiding boundary
    ///       leaks caused by direct object references.</li>
    ///   <li>{@code JMoleculesDddRules.valueObjectsMustNotReferToIdentifiables()} —
    ///       value objects must not refer to identifiable entities or aggregates.</li>
    /// </ul>
    public static ArchTests jmoleculesDdd() {
        return ArchTests.in(JFoundryRuleSets.JmoleculesDdd.class);
    }
}
