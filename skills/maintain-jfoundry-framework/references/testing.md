# Testing And Verification

## Choose The Narrowest Useful Test

Use module-scoped Maven commands first:

```bash
mvn -pl <module> test
```

Use `-am` when reactor dependencies must be built:

```bash
mvn -pl <module> -am test
```

For full confidence before release-sensitive changes:

```bash
mvn test
```

## Common Verification Targets

| Change | Verification |
|---|---|
| Domain model API | `mvn -pl :jfoundry-domain-core,:jfoundry-statemachine-core -am test` |
| Architecture rules and native annotation recognition | `mvn -pl jfoundry-testing/jfoundry-test-support -am test` |
| JDBC dialect or Inbox strategy | `./mvnw -pl :jfoundry-jdbc-tck -am test` and `./mvnw -pl :jfoundry-spring-integration-tests -am -Pit -Dit.test=JdbcContractsIT verify` |
| ArchUnit rules | `mvn -pl jfoundry-testing/jfoundry-test-support test` |
| Runtime adapter ring declaration or module boundary | `mvn -pl jfoundry-runtime/<runtime>/jfoundry-<runtime>-integration-tests -am test -Dtest=FrameworkModuleArchitectureTest -Dsurefire.failIfNoSpecifiedTests=false` (add `-Pit` for Spring) |
| Application SPI/core | `mvn -pl jfoundry-core/jfoundry-application/<module> test` |
| Transaction core | `mvn -pl jfoundry-core/jfoundry-application/jfoundry-transaction-core test` |
| Outbox core | `mvn -pl jfoundry-core/jfoundry-application/jfoundry-outbox-core test` |
| Inbox core | `mvn -pl jfoundry-core/jfoundry-application/jfoundry-inbox-core test` |
| MyBatis-Plus adapter | `mvn -pl jfoundry-integrations/<module> -am test` |
| Broker sender runtime adapter | `mvn -pl <runtime messaging module> -am test` |
| Spring runtime adapter | `mvn -pl jfoundry-runtime/jfoundry-spring/runtime/<module> -am test` |
| Boot auto-configuration | `mvn -pl jfoundry-runtime/jfoundry-spring/autoconfigure/<capability-module> -am test` |
| Spring middleware integration | `mvn -pl jfoundry-runtime/jfoundry-spring/jfoundry-spring-integration-tests -am -Pit verify` |
| Spring Native Image consumer | `mvn -pl jfoundry-runtime/jfoundry-spring/jfoundry-spring-integration-tests -am -Pnative package`, then probe `/jfoundry/native/ready` |
| Quarkus PostgreSQL middleware integration | `mvn -pl jfoundry-runtime/jfoundry-quarkus/jfoundry-quarkus-integration-tests -am -Pjvm-integration verify` |
| Quarkus Native Image integration | `mvn -pl jfoundry-runtime/jfoundry-quarkus/jfoundry-quarkus-integration-tests -Pnative verify` |
| Helidon PostgreSQL/JTA middleware integration | `mvn -pl jfoundry-runtime/jfoundry-helidon/jfoundry-helidon-integration-tests -am -Pjvm-integration verify` |
| Helidon JVM Redisson integration | `mvn -pl jfoundry-runtime/jfoundry-helidon/jfoundry-helidon-integration-tests -am -Pjvm-redisson verify` |
| Helidon Native Image integration | `mvn -pl jfoundry-runtime/jfoundry-helidon/jfoundry-helidon-integration-tests -am -Pnative-image package` |
| Starter POM | `mvn -pl <starter-module> -am test` or `mvn validate` for dependency shape |
| Release POM or Consumer POM | `bash scripts/verify-release-pom-metadata-test.sh && bash scripts/verify-release-pom-metadata.sh && bash scripts/verify-consumer-pom-test.sh` |

## Test Expectations

- Add focused unit tests near changed behavior.
- Add auto-configuration condition tests for new Boot wiring.
- Add ArchUnit self-tests for new architecture rules.
- `FrameworkModuleArchitectureTest` in each `jfoundry-runtime/<runtime>/jfoundry-<runtime>-integration-tests` module applies
  `FrameworkModuleRules` to the framework modules on its classpath. Helidon keeps adapters that need broker, JPA, or scheduling
  configuration off the `@HelidonTest` container classpath through a dedicated surefire execution: add a new Helidon adapter both
  to that module's test dependencies and to the `classpathDependencyExcludes` of the default execution.
- Add persistence tests for store or repository behavior.
- Add concurrency tests for claim, retry, idempotency, or state transition changes.
- Add runtime-local middleware integration tests only when behavior requires a concrete runtime, real database, broker, Testcontainers, or Native Image verification; keep framework-neutral tests next to the core or infrastructure implementation.
- Keep each supported runtime's verification explicit: a JVM middleware path that exercises real runtime wiring and a Native Image consumer startup check. Record an upstream limitation as an exception rather than claiming unsupported Native behavior. Helidon Native JTA and JPA are currently such exceptions; preserve the reproducible evidence in [Helidon issue #8863](https://github.com/helidon-io/helidon/issues/8863#issuecomment-5078931015).
- `jfoundry-spring-integration-tests` declares shared adapters with `test` scope, so nearest-wins mediation hides a runtime dependency that such an adapter gains later. When an adapter used at runtime by a `native-*` profile gains a dependency, promote that dependency to `compile` in the same profile; otherwise Spring AOT processing fails with `NoClassDefFoundError` while the JVM stages still pass. A change to a shared adapter requires the matching stage of every runtime that uses it, not only of the runtime that motivated the change.
- Mockito's Java agent is opt-in per module. When adding Mockito usage to test sources, or when a test framework loads Mockito during test startup, ensure the module has a test dependency that resolves `mockito-core` and override `mockito.javaagent.argLine` with `-javaagent:${org.mockito:mockito-core:jar}`. Do not enable the Mockito Java agent in modules that do not load Mockito during tests.

When changing public API, starter dependencies, configuration properties, table schemas, or release baselines, include compatibility impact in the final report even if tests pass.

## Merge-Gate Verification

Every repository change is integrated through a pull request. The GitHub `Merge gate` always runs and is the
required status check for `main`: documentation-only changes require documentation verification; code pull
requests require repository metadata, Dependency Review, unit tests, packaging, Maven 4 compatibility, and
every runtime middleware and Native Image job applicable to the changed scope (`main` pushes and manual
dispatches always run the full matrix). `skills/**` is documentation-only, together with
`README.md`, `README_ZH.md`, `CHANGELOG.md`, `AGENTS.md`, and `docs/**`. A change that also touches workflows, scripts, POMs,
or source code still requires code verification. A skipped, cancelled, or failed required runtime task is
not an acceptable result for a code change.

Before pushing a branch, select the narrowest CI-equivalent stage that covers the changed capability:

| Changed area | Required local preflight |
| --- | --- |
| Spring Boot auto-configuration, starter, dependency scope, or AOT hints | `scripts/verify-runtime-ci.sh spring --stage native` |
| Spring application-service event dispatch, JPA Outbox composition, or Flyway/AOT initialization | `scripts/verify-runtime-ci.sh spring --stage native-jpa` |
| Jakarta Persistence adapter read or query code, or a Quarkus JPA extension | `scripts/verify-runtime-ci.sh quarkus --stage native` |
| Spring Redisson lock adapter or starter | `scripts/verify-runtime-ci.sh spring --stage native-redisson` |
| Quarkus Redisson lock adapter | `scripts/verify-runtime-ci.sh quarkus --stage native-redisson` |
| Helidon JVM Redisson lock adapter | `scripts/verify-runtime-ci.sh helidon --stage jvm-redisson` |
| MyBatis-Plus persistence, Outbox/Inbox store, or Native hints | `scripts/verify-runtime-ci.sh spring --stage native-mybatis-plus` |
| Shared runtime contract or lifecycle behavior | Matching Spring, Quarkus, and Helidon stages |

Local preflight shortens feedback time; it never replaces the server-side merge gate.
