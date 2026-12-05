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
| `FrameworkModuleRules` | Guard jfoundry's own Onion ring declarations, keep domain and application code free of adapter and build-time dependencies, and keep wrapper annotations out of framework internals. |
| `AggregateRepositoryConventionRules` | Optional guardrails for jMolecules `Repository` and jfoundry `AggregateRepository` interfaces that expose query wrappers, paging APIs, or persistence service/mapper APIs. |
| `CqrsRules` | Optional architecture-neutral placement and dependency rules for CQRS commands, query models, handlers, and dispatchers. |
| `HexagonalConventionRules` | Hexagonal-only port, adapter, package, persistence-isolation, and secondary-side CQRS boundary conventions. |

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

## Maven Dependency

```xml
<dependency>
    <groupId>io.github.huahill</groupId>
    <artifactId>jfoundry-architecture-test</artifactId>
    <scope>test</scope>
</dependency>
```
