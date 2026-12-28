# Maven Central Release

This project has Maven Central publishing infrastructure for the public `huahill/jfoundry` repository.

## Metadata

The root POM publishes URL and SCM metadata for `https://github.com/huahill/jfoundry`. Releases from this line use `io.github.huahill:jfoundry-*`, while Java API packages remain under `io.huahill.jfoundry.*`. Artifacts already published as `io.github.xfoundries:jfoundry-*` stay at those coordinates and are not relocated or overwritten.

## Prerequisites

- Java 25.
- The checked-in Maven Wrapper, currently Maven `4.0.0-rc-7` with Consumer POM transformation enabled.
- Maven 4 for the project build, Maven 4.1 model checks, and release Consumer POM verification.
- Apache Maven `3.9.16` for the final Maven Central `deploy` lifecycle. Maven 3 is not a supported
  JFoundry source-build runtime; it is used only as the Central publication compatibility runtime.
- Python 3 for the standard-library publication-tree converter. The converter is a release helper and
  does not add a project or runtime dependency.
- PyYAML 6 for the Python-based GitHub workflow and Dependabot policy checks. CI installs it in the
  documentation-check job; local runs can use `python3 -m pip install --user 'PyYAML>=6,<7'`.
- A Sonatype Central Portal account with publishing rights for `io.github.huahill`.
- SNAPSHOT publishing enabled for the `io.github.huahill` namespace if publishing development snapshots.
- For local release dry-runs, a Maven server entry named `jfoundry` in `~/.m2/settings.xml`.
- For GitHub Actions publishing, use the repository environment `jfoundry` with these secrets:
  - `CENTRAL_USERNAME`: Sonatype Central Portal username or publishing token username.
  - `CENTRAL_PASSWORD`: Sonatype Central Portal password or publishing token password.
- For GitHub Actions releases only, also provide:
  - `GPG_PRIVATE_KEY`: ASCII-armored private key used to sign artifacts.
  - `GPG_PASSPHRASE`: passphrase for the private key.
- A GPG key available to Maven for local artifact signing.
- Release versions in all reactor POMs. Central releases must not publish `*-SNAPSHOT` versions.
- Real project URL and SCM metadata in `pom.xml`.

Do not commit Maven Central usernames, tokens, passwords, or GPG private keys. Keep them in
local environment variables, local `~/.m2/settings.xml`, or GitHub Actions secrets.

Example server configuration:

```xml
<servers>
  <server>
    <id>jfoundry</id>
    <username>${env.CENTRAL_USERNAME}</username>
    <password>${env.CENTRAL_PASSWORD}</password>
  </server>
</servers>
```

## GitHub Release Environment

Configure the credentials below in the repository environment named `jfoundry`. SNAPSHOT publishing
needs only the Central credentials; releases also need GPG.

| Secret | Value |
|--------|-------|
| `CENTRAL_USERNAME` | Sonatype Central Portal username or publishing token username |
| `CENTRAL_PASSWORD` | Sonatype Central Portal password or publishing token password |
| `GPG_PRIVATE_KEY` (release only) | ASCII-armored private key used to sign artifacts |
| `GPG_PASSPHRASE` (release only) | Passphrase for `GPG_PRIVATE_KEY` |

GitHub path: repository `Settings` -> `Environments` -> `jfoundry` -> `Environment secrets`.
Keep the credential-free `jfoundry-release-approval` environment separate. Restrict it to
`main`, require a maintainer review, and disable administrator bypass. The `publish` job waits
for the approval job before accessing `jfoundry`. Snapshot builds use only `jfoundry`.

## Local Verification

Run the regular package build first:

```bash
./mvnw -DskipTests package
```

Then run the release profile through `verify` so sources, Javadocs, and local signatures are exercised:

```bash
./mvnw -Prelease -DskipTests verify
```

The `verify` phase checks local artifact generation and signatures up to the GPG signing step. It does not upload or stage a Central Portal deployment bundle. The protected workflow uses Maven 4 for the complete build and Consumer POM checks, then uses the pinned Maven 3.9.16 executable for the Central `deploy` lifecycle.

If GPG is not configured locally, the release-profile verification may fail at the signing step. Failures before signing, including compilation, source JARs, Javadocs, metadata, placeholder metadata guards, or Central publishing plugin setup, must be fixed before release.

## Start a stable release from GitHub

Use [Actions → Prepare Release](https://github.com/huahill/jfoundry/actions/workflows/prepare-release.yml)
after the next development SNAPSHOT has merged. Complete the [acceptance checks](support-policy.md#stable-release-acceptance)
for the version you intend to publish. No local checkout is needed.

1. Select **Run workflow** on `main`. Enter a stable Maven version in `X.Y.Z` form, without
   `v`. Leave **Squash the version PR after its full CI passes** selected for automatic merge.
2. Review the version PR and the [changelog](../../CHANGELOG.md) from the run summary.
   Preparation archives the nonempty `Unreleased` section using the UTC preparation date.
   The completion workflow reuses that date when verifying the tree. With the default repository token, GitHub may
   require **Approve workflows** on the PR. Approve those checks to start CI. If automatic
   merge is off, squash the PR yourself once the full matrix passes.
3. Follow **Complete Release Preparation**. It regenerates the version change from the trusted
   base, checks the PR head, waits for Dependency Review and the merge gate, and verifies
   that the squash commit has the expected parent and tree. It then waits for CI on that
   exact commit and pushes an annotated tag. Token-created merges and tags need explicit
   workflow dispatches. The automation starts CI and Release for those events.
4. Review the API report and release checks. In **Release**, use **Review deployments**
   to approve `jfoundry-release-approval`. Publication credentials stay in the existing
   protected job. The next development version still arrives in a separate PR.

To avoid the PR workflow approval prompt, configure an optional private GitHub App owned by
the repository organization. Install it only on this repository with Contents read and Pull
requests write. Configure [GitHub Actions OIDC](https://github.com/actions/create-github-app-token#create-a-token-using-github-actions-oidc)
to trust only this repository's `prepare-release.yml` workflow on `refs/heads/main`.
Set the repository Actions variable `RELEASE_APP_CLIENT_ID` to its client ID. The installation
token is used only to open the PR. This setup does not remove the final publication approval.

If a check fails, the PR changes, or another commit reaches main, inspect the existing PR
before proceeding. Do not move a tag or overwrite a branch. If the completion run times out
while waiting for approval or CI, resolve the cause and re-run that job on its original ref.
After a tag has been pushed, retry **Release** with the existing tag instead of preparing it again.

## Publish

Release publication is performed by the protected GitHub Actions environment, not from an arbitrary
developer checkout. The release tag must point to a committed non-SNAPSHOT reactor whose POM version
matches the tag without its leading `v`. Prepare the change on a short-lived branch:

```bash
bash scripts/set-maven-reactor-version.sh "$PWD" "${RELEASE_VERSION}"
bash scripts/verify-release-pom-metadata.sh
```

For manual stable preparation, also run `python3 scripts/changelog.py prepare "$RELEASE_VERSION"`
once and commit the changelog alongside the POMs. For prereleases, leave `Unreleased` in place.
Preview either form with `python3 scripts/changelog.py notes "v$RELEASE_VERSION"`. The Release
workflow reads the tagged copy before deployment and uses the same notes on creation and retry.

Use the candidate or stable Maven version as `RELEASE_VERSION`. The script updates project and
parent versions, the Spring parent property and literal SCM tags together. A development snapshot
keeps the last release tag. Maven preserves expressions in independent consumer POMs, so those
tags must remain literal.

The release workflow checks out the requested annotated tag, verifies the tag-to-version relationship,
a clean source tree, and matching SCM tags on every independent publication POM. It then runs
`./mvnw -B -Prelease -DskipTests verify`, installs the complete reactor into an isolated repository,
and verifies Maven 4 Consumer POMs and consumer resolution for both direct Spring BOM imports and
business projects that inherit the supported Spring Boot parent. It checks for open High or Critical
Dependabot alerts, then downloads and checksum-verifies Apache Maven 3.9.16. It creates a temporary
publication tree from the immutable release source, converts Maven 4.1-only workspace elements to
Maven 4.0.0 syntax, restores explicit local parent coordinates, and runs the serial Central `deploy`
lifecycle there with the Maven-version Enforcer skipped. The workflow requires the plugin to report a Central
`deploymentId` before it treats the deployment as successful. It never changes POM versions or
pushes a branch during publication.

Maven 4 is still an RC release. JFoundry uses its official Consumer POM transformation because Maven
Central validates the POM that is deployed, rather than the build-time inheritance model. The source
POMs remain maintainable parent/BOM-based POMs; Maven 4 produces flattened Consumer POMs for child
artifacts. The workflow archives those transformed POMs and checks them with Maven 4 before publication.

The ordinary CI Maven 4 compatibility job performs the same isolated reactor installation and
Maven 4 consumer resolution before a release tag can be created. Its expected Spring Boot
parent version is read from the generated `jfoundry-spring-boot-dependencies` Consumer POM, so the
verification cannot remain green by sharing a stale hardcoded version with its test fixture. Release
POM metadata verification also requires each non-SNAPSHOT independent BOM or parent SCM tag to match
the project version; the next minor SNAPSHOT line retains the immediately preceding stable tag.

Maven 4.0.0-rc-7 remains the project build and Consumer POM verification runtime because the repository
uses the Maven 4.1.0 model. Maven 3.9.16 remains intentionally isolated to the final Central publication
step. Because Maven 3 must parse the project before it can honor `altDeploymentRepository`, it runs from
the temporary publication tree rather than from the Maven 4.1 source tree. The source tree keeps the
Maven 4.1 model; the generated tree is disposable and is never committed or tagged.

Every JFoundry publication POM, including the independent BOM POMs, configures the Central publishing
plugin with `autoPublish=true` and `waitUntil=PUBLISHED`. The workflow then verifies that Maven
Central's content repository resolves the exact `io.github.huahill:jfoundry-parent` POM for the
release version. It never creates the GitHub Release before that consumer-visible availability check
passes.

If Maven Central already exposes that exact coordinate, the workflow does not redeploy the version.
It records the existing publication, regenerates the evidence, and can complete a previously
interrupted GitHub Release publication. Maven Central release versions remain immutable.

Maven versions with a prerelease qualifier produce a GitHub prerelease and
are explicitly excluded from GitHub's Latest release selection. A release without such a qualifier
is published as the normal stable GitHub Release.

## Publish SNAPSHOTs

Central Portal supports publishing `*-SNAPSHOT` versions when SNAPSHOT publishing is enabled for
the namespace. SNAPSHOTs are deployed through Maven's standard deploy flow to the Central Portal
snapshots repository. This avoids the release-only staging path and works for all reactor modules,
including standalone BOM modules.

Publish the current development version locally with:

```bash
./mvnw -T 1 -DskipTests -nsu deploy \
  -DaltDeploymentRepository=jfoundry::https://central.sonatype.com/repository/maven-snapshots/ \
  -Daether.connector.basic.parallelPut=false \
  -Daether.connector.basic.upstreamThreads=1 \
  -Daether.transport.http.maxConnectionsPerRoute=1
```

`.mvn/maven.config` otherwise selects `-T 1C`. `-T 1` only publishes one reactor module at a time.
Resolver still uploads that module's JAR, POM, sources, Javadoc, and checksums together: the
default is `aether.connector.basic.parallelPut=true` with five upstream threads. Central Portal
answers that burst with Cloudflare error 1015 (HTTP 429). `-nsu` avoids refreshing snapshot
metadata while publishing. Requests made during an active block refresh the block, so wait for it
to expire instead of retrying immediately.

The current reactor version must end with `-SNAPSHOT`. Do not use the release workflow for
SNAPSHOTs; it intentionally rejects SNAPSHOT versions.

GitHub Actions publishes SNAPSHOTs through `.github/workflows/snapshot.yml`. It runs when `main`
is pushed and can also be started manually from the Actions tab. The workflow verifies that the
current root version is a SNAPSHOT before deploying. It installs the reactor locally, then publishes
up to 20 modules per chunk in reactor order. Maven 4 uses `-N` with `-pl` to prevent selected
aggregators from pulling their children into the same chunk. The workflow waits 60 seconds between
successful chunks. On HTTP 429 or Cloudflare error 1015, it waits 10 minutes before retrying the
affected chunk, with at most three attempts per chunk. Other deployment failures stop the workflow.

Each module becomes available as its snapshot metadata is updated. During a publish or after a
partial failure, consumers can resolve modules from different builds under the same `-SNAPSHOT`
version. Wait for the workflow to succeed before refreshing a full set of dependencies with `-U`.

Consumers must add the Central Portal snapshots repository to resolve these versions:

```xml
<repositories>
  <repository>
    <id>central-portal-snapshots</id>
    <url>https://central.sonatype.com/repository/maven-snapshots/</url>
    <releases>
      <enabled>false</enabled>
    </releases>
    <snapshots>
      <enabled>true</enabled>
    </snapshots>
  </repository>
</repositories>
```

## GitHub Release Publishing

1. Follow the [stable release acceptance checks](support-policy.md#stable-release-acceptance).
   A prerelease is optional. Merge the release-version change after the complete CI matrix passes.
2. Create and push an annotated tag for that exact commit. A stable tag has the form `vX.Y.Z`,
   with no prerelease suffix. A prerelease tag keeps its Maven qualifier.
3. Pushing the stable tag starts `Dispatch stable release`. That workflow has no Central or signing
   secrets. It verifies that the tag is annotated and reachable from `main`, then starts the trusted
   `Release` workflow on `main` with `release_tag` set to the tag. Approve `jfoundry-release-approval`
   after reviewing the tagged build and acceptance results. The publish job rejects a run whose workflow ref
   is not `refs/heads/main`, so publication always uses the reviewed workflow definition and then
   checks out the immutable tag as its source. Prerelease tags do not start the dispatcher. For a
   prerelease, or to retry a publication, manually run `Release` from the Actions page on `main`
   with the exact `release_tag` and approve the environment again.
4. Wait for the workflow to publish Central, verify public availability, upload and attest release
   evidence, and create the GitHub Release. The Release display title matches the immutable tag exactly,
   including its leading `v`; rerunning the workflow also restores that title if it was edited manually.
5. After a successful stable release, `Prepare next SNAPSHOT` creates a short-lived branch and pull
   request for the next minor `-SNAPSHOT` development version. Review and merge that PR before the
   next development changes. The workflow skips prerelease tags and does not write directly to `main`.
   A release started by the tag dispatcher also dispatches this preparation from the trusted `Release`
   workflow. GitHub does not deliver `workflow_run` for a run that `GITHUB_TOKEN` started, so the
   explicit dispatch preserves the same pull-request handoff. A release started manually from the
   Actions page still uses the `workflow_run` trigger.

Retry an interrupted workflow only when its immutable source remains correct. If the release source
must change, choose a new version and repeat the immutable-tag process; never move an existing tag.
