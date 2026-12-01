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
`@Layered`, or a custom `@ArchitecturalUnit` annotation, together with their sub-packages. The
native jMolecules rules inside the primary entrypoints are verified per unit:

- References inside a unit, and between a unit and code outside every unit, follow the existing
  ring and port rules.
- References between units depend on both ends: the referring role must be allowed to access other
  units (referrers), and the target unit must expose the referenced role (exposure).
- Without any declared unit, behavior is unchanged from before architectural units existed.
  jfoundry's own packages declare no units.

The defaults are strict:

| Style | Roles that may refer to other units | Roles exposed to other units |
|-------|-------------------------------------|------------------------------|
| Onion Simple and Onion Classical | Infrastructure ring | Infrastructure ring |
| Hexagonal | Secondary Adapter | Primary Adapter |

A modular business project that annotates packages with `@Module` therefore fails by default on
the common "order application service calls the inventory application service" reference.
`JFoundryRules` entrypoints keep these defaults; to adjust them, use the `jmolecules-archunit`
options API directly:

- Allow application-to-application calls: `OnionVerificationOptions.defaults().withDirectApplicationAccess()`
  or `HexagonalVerificationOptions.defaults().withDirectApplicationAccess()`. The Onion domain ring
  still cannot be referenced across units.
- Open one direction only: declare `@Onion(additionallyExposes = Onion.Exposure.APPLICATION)` or
  `@Hexagon(additionallyExposes = Hexagon.Exposure.PRIMARY_PORTS)` on the target unit; the referring
  unit stays limited by its own `refersVia`.
- Disable unit resolution: `withUnitResolver(ArchitecturalUnitResolver.none())` restores the
  single-architecture behavior over the whole analysis scope.

The Onion `Exposure` values do not include the domain ring, so a unit's domain model cannot be
referenced by another unit; cross-module collaboration goes through the application ring or uses
identifiers. `@Module` declares an architectural unit as well, so projects that already use it are
verified this way. `ArchitectureStyleRules.hexagonal_and_onion_must_not_be_mixed` still applies to
the whole analysis scope; it is not relaxed per unit.

## Maven Dependency

```xml
<dependency>
    <groupId>io.github.huahill</groupId>
    <artifactId>jfoundry-architecture-test</artifactId>
    <scope>test</scope>
</dependency>
```
