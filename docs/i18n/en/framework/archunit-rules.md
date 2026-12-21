# ArchUnit Architecture Rules

jfoundry turns architecture decisions into reusable ArchUnit rules. Business projects should enable
rules early, then tighten optional conventions as the model stabilizes.

## Recommended Start

```java
@AnalyzeClasses(packages = "com.mycompany.myapp")
class MyAppArchitectureTest {

    @ArchTest
    ArchTests architecture = JFoundryRules.hexagonalStrict();

    @ArchTest
    ArchRule adapterPackages = JFoundryRules.hexagonalAdapterPackageConvention(
            HexagonalAdapterPackageConvention.IN_OUT);

    @ArchTest
    ArchTests ddd = JFoundryRules.jmoleculesDdd();
}
```

`hexagonalStrict()` combines jfoundry baseline guards, native jMolecules Hexagonal rules, and
jfoundry implementation conventions. `jmoleculesDdd()` exposes selected official jMolecules DDD
rules.

All grouped entrypoints return ArchUnit `ArchTests`, so the JUnit 5 engine discovers every nested
rule without treating an `ArchRule[]` array as a single rule.

## Rule Groups

| Group | Purpose |
|-------|---------|
| `PersistenceRules` | Keep persistence implementations free of transaction boundary leakage and component scanning shortcuts. |
| `ValueObjectRules` | Require value objects to be immutable and to provide value semantics. |
| `ArchitectureStyleRules` | Require the selected primary style to be declared and prevent Hexagonal and Onion from being mixed in the same analysis scope. |
| `FrameworkModuleRules` | Guard jfoundry's own Onion ring declarations, keep domain and application code free of adapter and build-time dependencies. |
| `AggregateRepositoryConventionRules` | Optional guardrails for jMolecules `Repository` and jfoundry `AggregateRepository` interfaces that expose query wrappers, paging APIs, or persistence service/mapper APIs. |
| `CqrsRules` | Optional architecture-neutral placement and dependency rules for CQRS commands, query models, handlers, and dispatchers. |
| `HexagonalConventionRules` | Hexagonal-only port, adapter, package, persistence-isolation, and secondary-side CQRS boundary conventions. |
| `HexagonalUnitStructureRules` | Guard the inside of every `@Hexagon` unit for the port-only inbound policy: driving adapters enter through the inbound contract, the contract owns its vocabulary by default, application-core packages declare `@Application`, services stay narrow, and units stay away from the composition root. |

`FrameworkModuleRules` only target jfoundry's own packages. `io.huahill.jfoundry.infrastructure..`, `http..`, `web..`,
`webmvc..`, and `problem..` hold the technical, HTTP, web, and Problem Details adapters of the Onion infrastructure
ring, including the runtime adapters of each runtime. Spring Boot auto-configuration and Quarkus deployment modules
are assembly code and belong to no ring. The framework and each `jfoundry-<runtime>-integration-tests` module apply
these rules to the classes on their classpath; add a new runtime adapter module to the matching integration test
module's test classpath so that the self-check sees it.

`CqrsRules` does not import Hexagonal Port or Adapter roles. The rule that prevents secondary ports
and adapters from exposing CQRS entry models belongs to `HexagonalConventionRules`; Onion projects
use their ring rules plus the architecture-neutral CQRS rules without inventing Hexagonal roles.

`HexagonalConventionRules` accepts both global and capability-nested `port.in` / `port.out`
packages. It also prevents a Primary Port from depending on an outbound-port package and a
Secondary Port from depending on an inbound-port package. Put models shared by both directions in
a neutral application capability package. These direction checks are included by
`hexagonalConventions()` and `hexagonalStrict()`; Onion entrypoints do not import them.

Adapter package direction is a separate project convention. Select either `adapter.in` /
`adapter.out` or `adapter.primary` / `adapter.secondary` and enable
`hexagonalAdapterPackageConvention(...)` with the matching enum value. Both names express the same
Primary/Secondary Adapter roles; selecting one prevents aliases from becoming mixed package axes.
This rule is intentionally outside `hexagonalStrict()` because Hexagonal Architecture does not
mandate either package vocabulary. Onion projects do not use it.

## Entry Points

| Entry | Use when |
|-------|----------|
| `JFoundryRules.hexagonalStrict()` | Recommended Hexagonal project baseline. |
| `JFoundryRules.hexagonal()` | Native jMolecules Hexagonal rules plus jfoundry baseline guards. |
| `JFoundryRules.hexagonalGuards()` / `hexagonalStrictGuards()` | Hexagonal guards without the native style rule. |
| `JFoundryRules.onionSimpleGuards()` / `onionClassicalGuards()` | Onion guards without the native style rule. |
| `JFoundryRules.hexagonal(options)` / `onionSimple(options)` / `onionClassical(options)` | Whole-scope role rules plus separately configurable unit boundaries. |
| `JFoundryRules.hexagonalConventions()` | Only jfoundry Hexagonal implementation conventions. |
| `JFoundryRules.hexagonalAdapterPackageConvention(...)` | Enforce one selected Hexagonal Adapter package vocabulary. |
| `JFoundryRules.hexagonalUnitStructure(options)` | Guard the inside of every `@Hexagon` unit for projects choosing port-only access with an explicit inbound vocabulary. |
| `JFoundryRules.onionSimple()` | Onion Simple project baseline. |
| `JFoundryRules.onionClassical()` | Onion Classical project baseline. |
| `JFoundryRules.aggregateRepositoryConventions()` | Optional repository API hardening. |
| `JFoundryRules.jmoleculesDdd()` | Selected official jMolecules DDD rules. |

The Hexagonal, Onion Simple, and Onion Classical primary entrypoints fail when the analyzed scope
contains no matching architecture annotation. This is a fail-fast guard against a vacuous pass; it
requires at least one selected-style marker, not every possible role or ring in a partial scope.

## Architectural Units

jMolecules architectural units are packages annotated with `@Module`, `@Hexagon`, `@Onion`,
`@Layered`, or a custom `@ArchitecturalUnit` annotation, together with their sub-packages.
The existing no-argument entry points retain native jMolecules behavior:

- Inside each unit, the role dependency rules apply.
- References from one unit to another require an allowed referring role and an exposed target role.
- References from code outside every unit can target only types exposed by the target unit.
- References from a unit to code outside every unit are not restricted by the unit boundary rule.
- Without any declared unit, the role rules apply over the whole scope. jfoundry's own packages
  declare no units.

| Style | Default roles referring to other units | Default exposed roles |
|---|---|---|
| Onion Simple and Onion Classical | Infrastructure ring | Infrastructure ring |
| Hexagonal | Secondary Adapter | Primary Adapter |

The composition root is project-specific; jfoundry does not detect it automatically. Native
unit annotations stay native, including their `exposes` and `refersVia` declarations.
`ArchitectureStyleRules.hexagonal_and_onion_must_not_be_mixed` remains global, even across units.

### Separate role and unit boundary checks

Combine `hexagonalStrictGuards()` (or `hexagonalGuards()`, `onionSimpleGuards()`,
`onionClassicalGuards()`) with the corresponding options overload. The overload combines:

1. Default role dependency rules over the **whole analysis scope**, with unit resolution disabled.
2. Unit boundary rules using the supplied options, including their scope, referrers, and exposure.

Caller options affect only the second check. They do not change the first check's default
stereotype lookup or, for Hexagonal, its default verification depth. Null options are rejected.
A type excluded from the boundary scope remains subject to the role rules.
`hexagonalStrict()` is the strict guards plus the native style rule; its behavior is unchanged.

Analyze the whole application. Exclude the composition root and explicitly owned port signature
models only through the boundary options. Narrowing `@AnalyzeClasses` removes those types from
all checks. Applying a scope to the unsplit `JMoleculesArchitectureRules.ensureHexagonal(options)`
also narrows its role checks.

For the split Hexagonal recipe, place cross-unit calls in application code and explicitly permit
that referring role on each calling unit, for example:

```java
@org.jmolecules.architecture.hexagonal.Hexagon(
        exposes = org.jmolecules.architecture.hexagonal.Hexagon.Exposure.PRIMARY_PORTS,
        additionallyRefersVia = org.jmolecules.architecture.hexagonal.Hexagon.Referrer.APPLICATION)
package com.example.app.order;
```

The target exposes its primary ports. Boundary options such as
`withReferrers(Hexagon.Referrer.APPLICATION, ...)` or `withDirectApplicationAccess()` can also
permit the application referrer; the latter opens application exposure as well.
Onion projects use the matching Onion unit declarations or `OnionVerificationOptions`, with
application-ring exposure for application collaboration. Onion domain rings are never exposed.

This split is intentionally stricter than native per-unit role checking: a secondary adapter
referencing another unit's primary port violates the whole-scope role rule. A project selecting
that native adapter-mediated collaboration style must use a native scoped rule instead and account
for the role checks lost on excluded types; the split entry points do not support that style.

```java
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.junit.ArchTests;
import com.tngtech.archunit.core.importer.ImportOption.DoNotIncludeTests;
import com.tngtech.archunit.lang.ArchRule;
import io.huahill.jfoundry.test.archunit.JFoundryRules;
import org.jmolecules.archunit.HexagonalVerificationOptions;

import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideOutsideOfPackage;

@AnalyzeClasses(packages = "com.example.app", importOptions = DoNotIncludeTests.class)
class ArchitectureTest {
    @ArchTest
    static final ArchTests guards = JFoundryRules.hexagonalStrictGuards();

    @ArchTest
    static final ArchRule hexagonal = JFoundryRules.hexagonal(HexagonalVerificationOptions.defaults()
            .withScope(resideOutsideOfPackage("..boot..")
                    .and(resideOutsideOfPackage("..application.order.port.in.model.."))));
}
```

The model package in the example is a project-owned exclusion, not a universal naming convention.
With jMolecules ArchUnit 0.34.0, records in sub-packages of an `@Application` package have no
stereotype of their own. Exposing `PRIMARY_PORTS` does not expose those records, and adding
application exposure does not make the unannotated records exposed. Exclude explicitly selected
parameter/result models from the boundary check and keep a project rule allowing cross-unit
targets only through declared ports and their selected contract models. Do not exclude an entire
application package to hide model violations. The same lack of exposure for unannotated signature
models is covered by the Onion Simple and Classical fixtures.

Keep project assertions that every intended unit is declared. Two units calling each other create
a package cycle; record that decision and check package cycles **within each unit**, rather than
applying a global package-slice acyclicity rule that rejects the chosen collaboration. These checks
prove dependency direction and exposure, not data ownership or semantic independence.

### Structure inside a Hexagonal unit

The opt-in `hexagonalUnitStructure(options)` checks driving adapter access independently of
contract vocabulary. By default the contract owns its identifiers and enums. Application services
translate them to domain values. The structure checks also cover types without a role.

For values with the same meaning and lifecycle inside one unit, the builder accepts
`.allowInboundDomainValues(OrderId.class, Price.class, Currency.class)`. List each exact enum or
implementation of jMolecules `Identifier` or `ValueObject` you intend to share. The target must
live in the same unit's `..domain..` packages. Adapter and outbound port packages remain private.
This option never gives a driving adapter direct access to a domain type. For example, a command
factory may accept a string and build an approved identifier. An adapter calling the identifier's
factory directly still fails. Check contract dependencies alone with
`HexagonalUnitStructureRules.inboundContractStaysOutOfApplicationInternals(options)`.

Keep `@PrimaryPort` and `@SecondaryPort` on port interfaces. The interface checks in
`hexagonalConventions()` select directly annotated types. To include a port's own records in its
role, also annotate their homogeneous package. For example, a record returned only by a secondary
port can live in its `port.out` package with `@SecondaryPort` on `package-info.java`. Check shared
models and their field types before assigning a directional role. With the default jMolecules
role lookup, each subpackage needs its own declaration. Some JFoundry convention checks also
search parent packages.

Every package annotated with `@Hexagon` in the analyzed classes is one unit; a unit nested inside
another is checked on its own. For each unit, the rule checks that:

- **Driving adapters depend on the unit only through its inbound contract.** A driving adapter is a
  class in an `..adapter.in..` or `..adapter.primary..` package, or one that carries
  `@PrimaryAdapter` on itself or on one of its packages, wherever it lives. The inbound contract
  holds the types of the unit's inbound port packages (`..port.in..`, `..ports.in..`,
  `..port.inbound..`, `..ports.inbound..`, `..usecase..`, `..usecases..`), everything they reach
  through contract packages, the read models in packages ending in `.view`, and the failure
  vocabulary of the packages ending in `.failure`. A read model that no inbound port reaches stays
  private.
- **The inbound contract owns its vocabulary by default.** Every type in an inbound port, `.view` or
  `.failure` package may reference contract packages and explicitly selected local domain values.
  Domain, adapter and outbound port packages stay outside the contract even with a `.view` or
  `.failure` suffix. The check covers every direct dependency, including method bodies and
  unpublished views. A port returning an unlisted domain identifier fails even without a caller. Types
  outside the analyzed units, such as JDK types, are outside this check.
- **Every application-core package declares `@Application`.** Application-core packages lie under
  an `..application..` or `..app..` package of the unit and hold neither adapters, inbound
  contract, nor outbound ports. A package that holds nothing but its `package-info` needs no role.
- **Application services have at most the configured number of constructor parameters**, seven by
  default. Records, exceptions, compiler-generated classes, non-static member classes, and classes
  outside the application core are not measured.
- **No class of a unit depends on the composition root**, once the composition root is declared.

```java
@AnalyzeClasses(packages = "com.example.app", importOptions = DoNotIncludeTests.class)
class ArchitectureTest {
    @ArchTest
    static final ArchRule unitStructure = JFoundryRules.hexagonalUnitStructure(
            HexagonalUnitStructureOptions.builder()
                    .compositionRoot("com.example.app.boot..")
                    .maxConstructorParameters(7)
                    .build());
}
```

Dependencies are the ones ArchUnit records, which include parameter, return, and field types next to
calls. The composition root takes ArchUnit package identifiers and has to lie outside every unit;
without it, the last check is left out. Analyze the unit root packages together with their
`package-info`, otherwise no unit is found.

Each part fails instead of passing when it finds nothing to check. A scope with no `@Hexagon` unit,
driving adapter, inbound contract, application-core package, or application service reports what is
missing. That only proves the rule is live: keep a project assertion with a floor of your own, such
as the number of driving adapters, so that a renamed package cannot shrink the scope silently. The
rule does not replace the role rules or `hexagonalStrictGuards()`; secondary adapters, references
between units, package cycles inside a unit, and the collaboration between the capabilities of a
unit stay with those rules and with project rules.

## Maven Dependency

When upgrading from 1.x to 2.0, replace `jfoundry-architecture-test` with `jfoundry-test-support`. Keep `test` scope and existing Java imports.

```xml
<dependency>
    <groupId>io.github.huahill</groupId>
    <artifactId>jfoundry-test-support</artifactId>
    <scope>test</scope>
</dependency>
```
