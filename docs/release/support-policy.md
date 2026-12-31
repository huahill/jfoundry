# Support Policy

## Release Contract

JFoundry uses Semantic Versioning.

- Public APIs and configuration properties published by a released JFoundry artifact are stable
  within the same major line unless they are explicitly documented as limited support.
- A backward-incompatible API, configuration, SQL-template, or behavior change requires the next
  major version. A compatible deprecation remains available for at least one subsequent minor
  release and is described in release notes.
- Patch releases contain compatible fixes, dependency updates, documentation corrections, and
  security remediation. They do not intentionally change framework semantics.
- The latest stable release identifies the maintained major line. Report security issues as
  described in [SECURITY.md](../../SECURITY.md).

Record notable changes and deprecations in the [changelog](../../CHANGELOG.md).
[GitHub Releases](https://github.com/huahill/jfoundry/releases) publishes the matching version
entry with its comparison link and release evidence.
Keep migration steps in the [upgrade guide](../i18n/en/integration/upgrade.md).
Before each stable release, CI must compare the public APIs against the previous stable tag and
maintainers must verify the release build on every maintained expense-approval demo branch.
Review the `public-api-comparison` artifact from the package job. It compares public and protected
declarations from the previous release evidence and the current JARs using `javap`. Check moved
artifacts and behavioral changes separately.

## Platform Scope

The supported platform versions and Native Image evidence are maintained in the
[Compatibility Matrix](compatibility.md). The supported scope is deliberately bounded:

- The supported Spring Boot, Quarkus, and Helidon MP lines are supported only through their
  documented JFoundry assemblies.
- Spring Native Image coverage includes the base runtime, MyBatis-Plus/PostgreSQL,
  JPA Outbox/Flyway and Redisson/Redis paths.
- Quarkus Native Image is validated for the base PostgreSQL path plus a separate Redisson/Redis
  capability check.
- Helidon Native supports the documented CDI/Web consumer path. Helidon Native JTA and JPA are not
  supported until the upstream limitation documented in the compatibility matrix is resolved.
- Other databases, brokers, ORMs, deployment targets, and downstream dependency graphs require
  consumer-owned acceptance tests.

JFoundry does not supply authentication, authorization, an identity provider, a universal execution
context, production monitoring backends, backup/recovery, capacity guarantees, or disaster recovery.
Those remain application and operational responsibilities.

## Stable release acceptance

Publishing a separate release candidate is optional. For a direct stable release, install the
release build into an isolated Maven repository. Run each maintained expense-approval demo
against those external artifacts, including JVM and Native Image acceptance. Record the source
revision, version and results. Repeat acceptance if the artifacts change.

1. The annotated tag must point to the committed non-SNAPSHOT version. The complete CI matrix
   must pass for that exact commit.
2. Review compatibility, demo results, BOM imports and dependency alerts before tagging and
   publishing. Open High or Critical Dependabot alerts block publication.
3. The release profile must produce signed artifacts, source and Javadoc JARs and an aggregate
   CycloneDX SBOM. The workflow checks the consumer POMs and both SBOM formats before deployment.
4. After Central publication, check public resolution, signatures, checksums and GitHub provenance.
   Include supported scope, limitations and upgrade impact in the GitHub Release.

The stable GitHub Release is created only after Central publication succeeds. The
`Prepare next SNAPSHOT` workflow then opens a separate pull request for the next development
`-SNAPSHOT` version.
