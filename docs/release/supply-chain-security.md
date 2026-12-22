# Supply Chain Security

JFoundry protects its delivery path from reviewed source to Maven Central artifact. These controls
do not replace an application's authentication, authorization, secret management, or production
operations.

## Automated Controls

- Dependabot monitors Maven dependencies daily and GitHub Actions dependencies weekly.
- Dependency Review blocks pull requests that add a High or Critical known vulnerability, or one of
  the prohibited copyleft licenses: AGPL-3.0, GPL-2.0-only, GPL-3.0-only, and SSPL-1.0.
- CodeQL analyzes Java/Kotlin source and GitHub Actions workflows on pull requests, `main`, and a
  weekly schedule.
- External GitHub Actions are pinned to commit SHAs. Dependabot owns updates to those pins.
- The release build generates an aggregate CycloneDX SBOM for compile, runtime, provided, and system
  dependencies. It excludes test scope and runtime integration test projects. Before Central publication
  the workflow checks the release identity and compares the JSON and XML component coordinates.
- A release is refused when GitHub reports an open High or Critical Dependabot alert. The release
  workflow archives JARs, SBOMs, SHA-256 checksums, and GitHub build provenance.
- Maven Central artifacts are signed with the release GPG key. The protected release workflow waits
  for Central publication and independently verifies public Maven Central artifact resolution before
  creating the corresponding GitHub Release.

Dependency Review evaluates dependency changes in a pull request. Dependabot and the release check
cover vulnerabilities that become known after the dependency was introduced. A false-positive or
exception requires a documented maintainer decision linked from the affected pull request or release
notes; it must state the advisory, affected artifact, reason, compensating control, and expiry date.

## Dependabot Update Governance

- Dependabot version updates read Maven Central, not GitHub Releases. The Maven
  updater follows only `<modules>` lists, and ordinary groups do not cross directory
  jobs. Maven 4.1 `<subprojects>` aggregators are therefore invisible unless their
  manifests are named in `directories`. Keep one Maven update block pointed at `/`
  and an explicit `jfoundry-boms` manifest list. Do not scan `/jfoundry-runtime/*`:
  those aggregators use Maven 4.1 inferred parents and `${project.version}` imports,
  which Dependabot cannot evaluate. Do not use `/jfoundry-boms/*`: that wildcard
  creates one job per BOM directory and splits a platform pair into separate pull
  requests. Quarkus keeps plugin and processor versions on `quarkus.version` in
  `jfoundry-quarkus-build`, and the platform BOM on `quarkus.platform.version` in
  `jfoundry-quarkus-dependencies`. The property names must differ: when sibling
  modules define one property for more than one dependency, Dependabot rewrites
  only one of those POMs. Spring Boot keeps the parent version on
  `jfoundry-spring-boot-parent` and `spring-boot.version` on
  `jfoundry-spring-boot-dependencies`. Each pair is linked by an unpublished model
  4.0.0 reactor at `src/test/dependabot-reactor/pom.xml`, and that reactor is the
  only Dependabot directory for the pair. Those reactors are excluded from the
  Maven 4.1 source-model check, are not release subprojects, and are not published.
  The Quarkus build parent must keep a relativePath-only parent, without `groupId`,
  `artifactId`, or `version`. Dependabot fetches that path, rejects it as the parent,
  and does not adopt the root POM. The Spring Boot parent must keep an empty
  `<relativePath/>` so its external parent is not resolved as a local POM.
  Do not add `<modules>` to a 4.1.0 source POM, do not parent a published BOM from
  its build parent, and do not redeclare `quarkus.version` on the Quarkus runtime
  aggregator. Helidon and Spring Cloud each have one platform version source, so
  they stay as single manifest directories.
- Dependabot treats Spring Boot and Quarkus as platform units. The Spring Boot BOM, parent, and Maven
  plugin share one patch-and-minor group. The Quarkus BOM, extension build tools, processor, and Maven
  plugin share another group that must not set `update-types`. Dependabot compares only the first
  three numeric components, so a platform build such as 3.40.1.2 is neither major, minor, nor patch
  and is rejected by every group that sets `update-types`. These first-match groups precede the
  catch-all Maven patch group and the catch-all Maven minor group so related updates available in the
  same Dependabot run are proposed together. Spring Boot and the catch-all groups still limit routine
  updates to patch and minor. A Quarkus major stays inside the Quarkus coordinate group and is not
  bundled with unrelated Maven updates. Other major updates stay ungrouped so accidental publications
  can be closed without bundling them into a routine upgrade.
- Maven version-update pull requests do not rebase automatically when `main` moves. Rebase the next
  candidate with `@dependabot rebase` before merging. This prevents one merge from retriggering the
  full CI matrix on every remaining Dependabot pull request. Pull requests opened before this setting
  still rebase for up to 30 days.
- Maven version updates use explicit zero-day cooldown settings. Omitting `cooldown` would leave
  Dependabot's default three-day delay in place. Security updates are never delayed by cooldown.
  A grouped update whose coordinates did not publish the same version is closed rather than merged.
- Grouping does not prove that every coordinate in a platform has published the same version.
  Repository POM contracts require the Spring Boot parent to match the consumer BOM and the Quarkus
  build parent's `quarkus.version` to match the consumer BOM's `quarkus.platform.version`. The Quarkus runtime aggregator must not declare
  `quarkus.version`. An incomplete platform update therefore fails the `Merge
  gate` instead of changing the supported baseline. Helidon has one platform version source in its
  consumer BOM and does not need a multi-coordinate group.
- Only Maven-only patch pull requests may be queued for squash auto-merge, and they merge only after
  Dependency Review and the `Merge gate` succeed. Minor and major Maven updates require manual review.
  The complete supported runtime matrix remains the compatibility boundary for runtime changes.
- Runtime platform dependency-management updates are not ignored, with one baseline-bound exception.
  Helidon's upstream line is JDK-aligned: Tip releases at major 27 and later require the JDK their
  major number names, above this repository's Java 25 baseline, while Helidon 4.5 remains the
  supported long-term line. `io.helidon:helidon-dependencies` therefore ignores versions `>= 27`;
  Helidon 4.5 LTS updates stay visible, and the ignore floor must be raised or removed in the same
  change that raises the Java baseline. `scripts/verify-supply-chain-workflows.py` pins this as the
  only ignore rule. Spring Boot, Spring Cloud, Spring Cloud Alibaba, Quarkus, and Helidon otherwise
  remain visible to dependency update and security monitoring; ignore rules never suppress security
  updates.
- CodeQL `init` and `analyze` updates are atomic: they are upgraded together in the same pull request.
  GitHub Actions updates, including CodeQL updates, are never eligible for Maven auto-merge.

## Required Repository Settings

Repository administrators must enable all of the following in GitHub repository security settings:

1. Dependency Graph, Dependabot alerts, and Dependabot security updates.
2. Secret scanning and push protection.
3. GitHub Actions full-length SHA pinning after verifying every workflow is pinned.
4. The `jfoundry` deployment environment with Maven Central and GPG secrets, and a separate
   `jfoundry-release-approval` environment restricted to `main` with required release reviewers
   and administrator bypass disabled.
5. An active tag ruleset for `refs/tags/v*` that prohibits deletion and updates without bypass actors.
6. The active main-branch ruleset that requires the `Merge gate` status check and allows only
   `Squash and merge`. `Merge gate` requires the CI-integrated Dependency Review job for every full-change
   pull request; documentation-only pull requests are exempt because they cannot change dependencies.
7. The repository Actions setting that allows GitHub Actions to create pull requests, while leaving
   the default workflow token permission at read. The preparation workflows only open their PRs.
   They never approve or merge them. For a maintainer-requested stable release, the separate
   `Complete Release Preparation` workflow can squash the generated version PR after checking
   its source, exact tree, Dependency Review and merge gate. It never approves a review or
   bypasses branch protection. Dependabot patch auto-merge has its own eligibility checks.

The release environment must contain `CENTRAL_USERNAME`, `CENTRAL_PASSWORD`, `GPG_PRIVATE_KEY`, and
`GPG_PASSPHRASE`. Those values must never be committed, printed, or copied into issue discussions.

## Release Evidence

For every stable release and release candidate, retain the immutable Git tag, successful CI run,
Central publication record, SBOM, checksums, GPG signatures, source POMs, and provenance attestation.
The workflow uploads Central deployment details before collecting the remaining release evidence, so
the deployment status remains available if later evidence collection fails. The final release-evidence
archive contains the deployment log, source commit, GitHub workflow URL, and a checksum manifest; it
is attached to the GitHub Release after Maven Central availability is verified. The tag must identify
the exact non-SNAPSHOT source that generated the published POMs and artifacts.

## License Decisions

Apache-2.0, MIT, and BSD-family licenses are normally acceptable. The automated Dependency Review
gate rejects only the prohibited licenses listed above. A dependency with another license,
dual-license terms, or an unknown license requires a recorded legal and maintainer decision before
introduction. This policy applies to direct and transitive runtime dependencies; test-only
dependencies remain visible in development review but do not appear in a release SBOM.
