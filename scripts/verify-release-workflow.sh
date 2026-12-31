#!/usr/bin/env bash

set -euo pipefail

workflow_file="${1:-.github/workflows/release.yml}"
pom_file="${2:-pom.xml}"
bom_pom_files=(
    "jfoundry-boms/jfoundry-dependencies/pom.xml"
    "jfoundry-boms/jfoundry-foundation-dependencies/pom.xml"
    "jfoundry-boms/jfoundry-jakarta-dependencies/pom.xml"
    "jfoundry-boms/jfoundry-helidon-dependencies/pom.xml"
    "jfoundry-boms/jfoundry-quarkus-dependencies/pom.xml"
    "jfoundry-boms/jfoundry-spring-boot-dependencies/pom.xml"
)

if [[ ! -f "${workflow_file}" ]]; then
    echo "Release workflow does not exist: ${workflow_file}" >&2
    exit 1
fi

if [[ ! -f "${pom_file}" ]]; then
    echo "Release Maven configuration does not exist: ${pom_file}" >&2
    exit 1
fi

script_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
publication_tree_generator="${script_dir}/generate-maven3-publication-tree.sh"
if [[ ! -x "${publication_tree_generator}" ]]; then
    echo "Maven 3 publication-tree generator does not exist or is not executable: ${publication_tree_generator}" >&2
    exit 1
fi

require_text() {
    local text="$1"
    if ! grep -Fq -- "${text}" "${workflow_file}"; then
        echo "Release workflow must contain: ${text}" >&2
        exit 1
    fi
}

require_count() {
    local text="$1"
    local expected_count="$2"
    local actual_count

    actual_count="$(grep -Fc -- "${text}" "${workflow_file}" || true)"
    if [[ "${actual_count}" != "${expected_count}" ]]; then
        echo "Release workflow must contain ${expected_count} occurrence(s) of: ${text}" >&2
        exit 1
    fi
}

require_pom_text() {
    local text="$1"
    if ! grep -Fq -- "${text}" "${pom_file}"; then
        echo "Release Maven configuration must contain: ${text}" >&2
        exit 1
    fi
}

forbid_text() {
    local text="$1"
    if grep -Fq -- "${text}" "${workflow_file}"; then
        echo "Release workflow must not contain: ${text}" >&2
        exit 1
    fi
}

require_text "workflow_dispatch:"
require_text "release_tag:"
require_text "if: github.ref == 'refs/heads/main'"
require_text "environment: jfoundry"
require_text 'RELEASE_TAG: ${{ inputs.release_tag }}'
require_text 'python3 scripts/verify-release-sbom.py target "${version}"'
require_text 'cp target/bom.json target/bom.xml release-evidence/sboms/'
sbom_line="$(grep -n -F 'python3 scripts/verify-release-sbom.py' "${workflow_file}" | head -n 1 | cut -d: -f1)"
deploy_line="$(grep -n -F -- '-Denforcer.skip=true deploy' "${workflow_file}" | head -n 1 | cut -d: -f1)"
if [[ -z "${deploy_line}" || "${sbom_line}" -ge "${deploy_line}" ]]; then
    echo "Check the aggregate SBOM before publishing to Central." >&2
    exit 1
fi
require_text 'ref: ${{ inputs.release_tag }}'
require_text 'test "${GITHUB_REF}" = "refs/heads/main"'
require_text "github.actor == 'github-actions[bot]'"
require_text 'gh workflow run prepare-snapshot.yml --repo "${GITHUB_REPOSITORY}" --ref main'
require_text "Verify immutable release source"
require_text "Verify complete CI"
require_text 'test "${RELEASE_TAG}" = "v${version}"'
require_text 'test -z "$(git status --porcelain)"'
require_text "bash scripts/verify-release-pom-metadata.sh"
require_count "bash scripts/maven-project-version.sh" 2
forbid_text "sed -n 's/^\\[INFO\\] \\[stdout\\] //p'"
require_text "gh run view"
require_text "actions: read"
require_text "contents: write"
require_text 'GH_TOKEN: ${{ github.token }}'
require_text "-Prelease -DskipTests verify"
require_text "Verify Maven Central Consumer POMs"
require_text "verify-consumer-pom.sh"
require_text "Install Apache Maven 3 for Central publication"
require_text "MAVEN_3_VERSION"
require_text "MAVEN_3_SHA512"
require_text "sha512sum --check --status"
require_text 'apache-maven-${MAVEN_3_VERSION}-bin.tar.gz'
require_text "Generate Maven 3 publication tree"
require_text "git show origin/main:scripts/generate-maven3-publication-tree.sh"
require_text 'bash "${generator}" "${publication_tree}" "${GITHUB_WORKSPACE}"'
require_text 'steps.maven_3.outputs.executable'
require_text 'cd "${{ steps.maven_3_tree.outputs.path }}"'
require_text "-Denforcer.skip=true deploy"
require_text '"-DaltDeploymentRepository=jfoundry::file:${RUNNER_TEMP}/jfoundry-release-deployment"'
require_text 'tee "${GITHUB_WORKSPACE}/central-deploy.log"'
require_text "deployment_id="
require_text "deploymentId: ([[:alnum:]-]+)"
require_text 'if [[ -z "${deployment_id}" ]]'
require_text "Check Maven Central publication"
require_text "Verify Maven Central publication"
require_text "repo.maven.apache.org/maven2"
require_text 'jfoundry-parent-${RELEASE_VERSION}.pom'
require_text "git merge-base --is-ancestor"
require_text "origin/main"
require_text "git fetch origin +refs/heads/main:refs/remotes/origin/main --no-tags"
require_text 'central_status="$('
require_text "--write-out '%{http_code}'"
require_text "200)"
require_text "404)"
require_text "Central publication lookup returned unexpected HTTP status"
require_text "Verify Dependabot security alerts"
require_text "dependabot/alerts"
require_text "security-events: read"
require_text "vulnerability-alerts: read"
require_text "attestations: write"
require_text "id-token: write"
require_text "actions/attest-build-provenance"
require_text "central-deploy.log"
require_text "Central Publishing did not report a deploymentId."
require_text "release-evidence/consumer-poms"
require_text "release-evidence/signatures"
require_text "release-metadata.txt"
require_text "target/*.asc"
require_text "! -path '*/target/project-local-repo/*'"
require_text "central-deployment.txt"
require_text "Archive release evidence"
require_text "tar -czf release-evidence.tar.gz release-evidence"
require_text "subject-path: release-evidence.tar.gz"
require_text "gh release create"
require_text "gh release edit"
require_count '--title "${RELEASE_TAG}"' 2
require_text "--verify-tag"
require_text "--draft=false"
require_text "is_prerelease=false"
require_text "--prerelease"
require_text "--latest=false"
require_text "always()"

require_pom_text "<autoPublish>true</autoPublish>"
require_pom_text "<waitUntil>PUBLISHED</waitUntil>"
for bom_pom_file in "${bom_pom_files[@]}"; do
    if [[ ! -f "${bom_pom_file}" ]]; then
        echo "Standalone BOM release Maven configuration does not exist: ${bom_pom_file}" >&2
        exit 1
    fi
    pom_file="${bom_pom_file}"
    require_pom_text "<autoPublish>true</autoPublish>"
    require_pom_text "<waitUntil>PUBLISHED</waitUntil>"
done

immutable_source_line="$(grep -n -F "Verify immutable release source" "${workflow_file}" | head -n 1 | cut -d: -f1)"
release_pom_metadata_line="$(grep -n -F "bash scripts/verify-release-pom-metadata.sh" "${workflow_file}" | head -n 1 | cut -d: -f1)"
complete_ci_line="$(grep -n -F "Verify complete CI" "${workflow_file}" | head -n 1 | cut -d: -f1)"
if [[ -z "${immutable_source_line}" || -z "${release_pom_metadata_line}" || -z "${complete_ci_line}" ||
      "${release_pom_metadata_line}" -le "${immutable_source_line}" ||
      "${release_pom_metadata_line}" -ge "${complete_ci_line}" ]]; then
    echo "Release POM metadata must be verified as part of the immutable release source step." >&2
    exit 1
fi

central_verification_line="$(grep -n -F "Verify Maven Central publication" "${workflow_file}" | head -n 1 | cut -d: -f1)"
github_release_line="$(grep -n -F "Create GitHub Release" "${workflow_file}" | head -n 1 | cut -d: -f1)"
if [[ -z "${central_verification_line}" || -z "${github_release_line}" || "${github_release_line}" -le "${central_verification_line}" ]]; then
    echo "GitHub Release creation must follow Maven Central publication verification." >&2
    exit 1
fi

forbid_text "versions-maven-plugin"
forbid_text "versions:set"
forbid_text "git push"
forbid_text "tags:"
forbid_text "Verify Maven 4 Central readiness"
forbid_text "MAVEN_CENTRAL_MAVEN4_READY"
forbid_text "Maven 4 final"
forbid_text './mvnw -B -T 1 -Prelease -DskipTests deploy'
forbid_text 'mvn -B -T 1 -Prelease -DskipTests deploy'
forbid_text '"$(command -v mvn)" "$(pwd)/mvnw"'
forbid_text "org.sonatype.central:central-publishing-maven-plugin:0.11.0:publish"
forbid_text "./mvnw -B -Prelease -DskipTests verify \\"
forbid_text "-DforceStdout | tail -n 1"
forbid_text "search.maven.org/solrsearch/select"
forbid_text "subject-path: release-evidence/**"
forbid_text '--title "JFoundry '

release_evidence_archive_line="$(grep -n -F "Archive release evidence" "${workflow_file}" | head -n 1 | cut -d: -f1)"
provenance_line="$(grep -n -F "Attest release artifact provenance" "${workflow_file}" | head -n 1 | cut -d: -f1)"
if [[ -z "${release_evidence_archive_line}" || -z "${provenance_line}" || "${provenance_line}" -le "${release_evidence_archive_line}" ]]; then
    echo "Release evidence must be archived before provenance attestation." >&2
    exit 1
fi

echo "Release workflow verification passed: ${workflow_file}"
