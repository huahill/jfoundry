---
name: maintain-jfoundry-framework
description: Use when modifying the jfoundry framework repository itself, including module boundaries, public APIs, jMolecules architecture annotations, ArchUnit rules, Maven BOMs, starters, Spring Boot auto-configuration, runtime or infrastructure adapters, Outbox/Inbox internals, release compatibility, or framework documentation.
---

# Maintain JFoundry Framework

## Purpose

Use this skill when changing this repository as a framework. It protects jfoundry's module boundaries, dependency direction, starter semantics, public API compatibility, and verification discipline.

Do not apply this skill to downstream business projects that merely consume jfoundry. Consumer-facing guidance is outside this repository's framework-maintenance scope.

When framework docs, examples, or test fixtures mention DDD modeling concepts, keep the wording source-aware: distinguish DDD concepts from JFoundry conventions, and avoid presenting project recommendations as universal DDD rules.

## Maintenance Workflow

1. Classify the task: domain API, architecture annotation/rule, application SPI, transaction contract, infrastructure adapter, Spring runtime adapter, Web MVC adapter, Boot auto-configuration, starter, BOM, SQL template, verification, docs, release compatibility, or integration test.
2. Read the matching reference:
   - `references/module-boundaries.md` for dependency direction and module roles.
   - `references/feature-placement.md` before adding or moving code.
   - `references/starters-and-boms.md` before changing dependency management or starter modules.
   - `references/testing.md` before choosing verification commands.
   - `references/common-change-recipes.md` for recurring framework changes (including hot-path JDBC store queries).
3. Inspect existing modules and tests that already implement the same pattern.
4. For a shared contract or runtime lifecycle behavior, inventory every supported runtime with an equivalent capability before editing. Today that normally means Spring, Quarkus, and Helidon; do not infer that an optional capability exists in all three.
5. Make the smallest change that preserves framework-neutral core contracts and explicit runtime integration.
6. Add or update focused tests next to each affected runtime module. A successful test in one runtime does not validate the other runtime adapters.
7. Run the narrowest Maven verification first, then broader verification when public APIs, starters, auto-configuration, or cross-module behavior changed.
8. Call out compatibility impact when changing public APIs, starter dependencies, configuration properties, table schemas, event routing, or state transitions.
9. Classify the downstream contract notice below. The framework change is complete without opening another repository.
10. For runtime, starter, dependency-scope, Native Image, or infrastructure-adapter changes, select and run the matching local CI stage from `references/testing.md`; `mvn test` alone does not validate AOT or Native Image classpaths.
11. Submit framework changes through a short-lived branch and pull request. The server-side `Merge gate` is authoritative; integrate only after it succeeds, using `Squash and merge` to keep `main` linear. The squash commit subject is the pull request title.

## Downstream Contract Notice

Record one line in the change report. Do not edit `huahill/domain-architecture-skills` from this repository.

- `downstream contract: none` when the change is a versioned fact. Coordinates, properties, signatures, algorithms, and compatibility matrices belong in this repository's documentation.
- `downstream contract: review` only when a duty every business project must follow is now false, or a new landing or anti-reinvention duty applies to every business project. Name that duty, not the new API or call sequence. The review target is `skills/using-jfoundry` in `huahill/domain-architecture-skills`.

## Cross-Runtime Consistency

Before changing a framework-neutral contract or a behavior implemented by runtime adapters, make an explicit coverage table for the affected capability:

| Check | Required action |
| --- | --- |
| Runtime inventory | Identify the Spring, Quarkus, and Helidon modules that implement the behavior, including corresponding deployment or auto-configuration modules. |
| Semantic contract | State the externally observable behavior that must be equal across supported runtimes, such as transaction phase, event ordering, error mapping, context propagation, or retry semantics. |
| Deliberate exception | When a runtime intentionally does not offer the capability, record the limitation and its reason in the relevant documentation or issue; do not silently omit it or add a pretend implementation. |
| Verification | Run focused tests for every affected runtime adapter. Add parity tests for commit/rollback, ordering, failure, or lifecycle behavior when those semantics are shared. |

Apply runtime-specific APIs only inside their runtime adapters. Put a shared semantic marker or contract in the framework-neutral core only when it expresses behavior needed by more than one runtime. Do not move lifecycle APIs such as Spring transaction synchronization or JTA callbacks into core merely to make the implementations look uniform.

Keep logging contracts portable across runtimes. Shared Jakarta or framework-neutral adapters should accept a
logging callback or SPI rather than bind to a concrete runtime logging system. A concrete runtime adapter should
use the facade that its runtime guarantees, such as SLF4J in Quarkus or `System.Logger` in Helidon. Cross-runtime
consistency means equal observable logging behavior, configuration, and redaction, not necessarily the same API.

## Java Platform Baseline

Treat the root POM's `maven.compiler.release` as the source of truth for Java language and JDK API choices. Before adding or modifying Java code:

1. Read the configured release and use APIs that are stable in that release; do not introduce preview features into framework code without an explicit project decision.
2. Prefer a stable, semantically better API available in the target release over a legacy alternative retained only by habit. For example, use `ScopedValue` for dynamically scoped contextual state when lexical binding is the intended model.
3. Do not mechanically replace every older API. `ThreadLocal` remains appropriate when mutable, thread-owned state is genuinely required; record the reason when retaining it is non-obvious.
4. Verify the affected module with the configured Java baseline, including a focused regression test when the choice prevents a return to an unsuitable API.

At transaction, resource, or lifecycle boundaries, catching `Error` is permitted only to perform mandatory
cleanup or invalidate state before immediately rethrowing it. Do not recover from or wrap an `Error`. If cleanup
fails while another `Exception` or `Error` is already in flight, retain the original failure and attach each
cleanup failure with `Throwable.addSuppressed`; add focused tests for both the primary and cleanup failures.

## Exception Policy

Expected use-case and domain failures use the closed catalogs. Programmer and configuration preconditions stay JDK exceptions.

- Read `ApplicationException` for the application catalog: `InvalidArgumentException`, `NotFoundException`, `ConflictException`, and `ExternalAccessException`. Domain failures use `DomainRuleViolationException` and `DomainStateException`.
- HTTP mapping for that catalog is documented in `docs/i18n/en/capabilities/web.md` and `docs/i18n/zh/capabilities/web.md`. Do not copy the status table into this skill.
- `IllegalArgumentException` and `IllegalStateException` are correct for programmer preconditions and API misuse, including blank constructor arguments, invalid annotation attributes, and impossible internal state. Do not convert them to `InvalidArgumentException`. That type is caller-facing invalid use-case input and becomes an HTTP 400 detail.
- Do not fold a specific caller-catchable outcome, such as `DistributedLockUnavailableException`, into the HTTP catalog unless the public behavior change is intentional.
- An IDE duplicate-expression hint is a readability cleanup, not an architecture rule.

## Non-Negotiable Boundaries

For every module-placement decision, apply Onion Simple as defined in `references/module-boundaries.md`.

- Keep `jfoundry-domain`, `jfoundry-test-support`, and `jfoundry-application` modules independent of Spring, Spring Boot, web frameworks, broker clients, persistence framework details, CDI, and Jakarta runtime APIs.
- Keep Spring Framework runtime adapters under `jfoundry-runtime/jfoundry-spring/runtime`.
- Keep portable JAX-RS and JTA implementations shared by Jakarta-based runtimes under
  `jfoundry-runtime/jfoundry-jakarta`; keep registration and lifecycle behavior in each concrete runtime.
- Keep Spring Boot auto-configuration only in capability-specific modules under `jfoundry-runtime/jfoundry-spring/autoconfigure`.
- Keep Spring Boot starters as dependency entry points. Do not put Java runtime logic in starter modules.
- Keep neutral JDBC stores under `jfoundry-core/jfoundry-infrastructure` and optional technology adapters under `jfoundry-integrations`.
- A framework-neutral infrastructure adapter may use a narrowly scoped portable Jakarta specification API
  when it expresses the adapter's technical contract. Keep providers, CDI/JAX-RS/JTA container integration,
  and runtime exception classification in runtime modules; Domain and Application modules remain Jakarta-free.
- Keep reusable test helpers and architecture rules under `jfoundry-testing/jfoundry-test-support`.
- Keep runtime-specific integration verification in the direct `jfoundry-runtime/<runtime>/jfoundry-<runtime>-integration-tests` module; keep framework-neutral tests beside their core or infrastructure implementation.
- Do not make default starters heavy. Outbox, Inbox, broker adapters, and MyBatis-Plus store adapters must remain explicit capability choices. A runtime's built-in local domain-event transport is not one of those optional capabilities.

## Source Documents

Prefer current repository documents and code over memory:

- `../../docs/i18n/en/framework/framework-boundaries.md`
- `../../docs/i18n/en/framework/architecture-styles.md`
- `../../docs/i18n/en/framework/archunit-rules.md`
- `../../docs/i18n/en/capabilities/reliable-messaging.md`
- `../../docs/i18n/en/capabilities/web.md`
- `../../docs/i18n/zh/capabilities/web.md`
- `../../docs/i18n/en/modeling/index.md`
- `../../docs/i18n/en/modeling/domain-event.md`
- `../../docs/i18n/en/modeling/repository-vs-read-contracts.md`
- `docs/release/compatibility.md`
- `AGENTS.md` for repository-wide language, SQL template, and project skill policy
- top-level `pom.xml` and module POMs
- nearby tests in the module being changed

## Changelog

Follow the repository changelog policy for user-facing changes. Record the affected
capability, compatibility impact and an upgrade link when needed in
[Unreleased](../../CHANGELOG.md#unreleased). Leave version assignment to release preparation.

## Output Discipline

When reporting a framework change, include:

- modules touched
- boundary decision made
- tests or verification command run
- compatibility or migration impact
- downstream contract: `none` or `review`
