#!/usr/bin/env bash

set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
VERIFY_SCRIPT="${ROOT_DIR}/scripts/verify-supply-chain-workflows.sh"

assert_accepts() {
    if ! bash "${VERIFY_SCRIPT}" "$1"; then
        echo "Expected supply-chain workflow verification to succeed for $1." >&2
        exit 1
    fi
}

assert_rejects() {
    if bash "${VERIFY_SCRIPT}" "$1" >/dev/null 2>&1; then
        echo "Expected supply-chain workflow verification to reject $1." >&2
        exit 1
    fi
}

assert_rejects_with_message() {
    local output
    if output="$(bash "${VERIFY_SCRIPT}" "$1" 2>&1)"; then
        echo "Expected supply-chain workflow verification to reject $1." >&2
        exit 1
    fi
    if ! grep -Fqx -- "$2" <<< "${output}"; then
        echo "Expected supply-chain workflow verification to reject $1 with: $2" >&2
        echo "Actual output: ${output}" >&2
        exit 1
    fi
}

temp_dir="$(mktemp -d)"
trap 'rm -rf "${temp_dir}"' EXIT
mkdir -p "${temp_dir}/.github/workflows"

write_compliant_dependabot() {
    cat > "${temp_dir}/.github/dependabot.yml" <<'YAML'
version: 2
updates:
  - package-ecosystem: maven
    directories:
      - "/"
      - "/jfoundry-boms/jfoundry-dependencies"
      - "/jfoundry-boms/jfoundry-foundation-dependencies"
      - "/jfoundry-boms/jfoundry-jakarta-dependencies"
      - "/jfoundry-boms/jfoundry-helidon-dependencies"
      - "/jfoundry-boms/jfoundry-quarkus-build/src/test/dependabot-reactor"
      - "/jfoundry-boms/jfoundry-spring-boot-parent/src/test/dependabot-reactor"
    schedule:
      interval: weekly
    cooldown:
      default-days: 0
      semver-major-days: 0
      semver-minor-days: 0
      semver-patch-days: 0
    rebase-strategy: disabled
    groups:
      jfoundry-spring-boot-platform:
        patterns:
          - org.springframework.boot:spring-boot-dependencies
          - org.springframework.boot:spring-boot-starter-parent
          - org.springframework.boot:spring-boot-maven-plugin
        update-types: [patch, minor]
      jfoundry-quarkus-platform:
        patterns:
          - io.quarkus.platform:quarkus-bom
          - io.quarkus:quarkus-extension-maven-plugin
          - io.quarkus:quarkus-extension-processor
          - io.quarkus:quarkus-maven-plugin
      jfoundry-maven-patches:
        patterns: ["*"]
        update-types: [patch]
      jfoundry-maven-minors:
        patterns: ["*"]
        update-types: [minor]
    ignore:
      - dependency-name: io.helidon:helidon-dependencies
        versions: [">= 27"]
  - package-ecosystem: github-actions
    directory: /
    schedule:
      interval: weekly
    groups:
      github-codeql-action:
        patterns: [github/codeql-action/*]
YAML
}

write_compliant_auto_merge_workflow() {
    cat > "${temp_dir}/.github/workflows/auto-merge-dependabot.yml" <<'YAML'
name: Auto-merge Dependabot Maven updates

on:
  pull_request_target:
    types: [opened, reopened, synchronize]

permissions:
  contents: write
  pull-requests: write

jobs:
  enable-auto-merge:
    if: >-
      github.event.pull_request.user.login == 'dependabot[bot]' &&
      github.event.pull_request.base.ref == 'main'
    runs-on: ubuntu-latest
    steps:
      - name: Verify Maven-only update
        id: scope
        env:
          GH_TOKEN: ${{ github.token }}
          PR_NUMBER: ${{ github.event.pull_request.number }}
          REPOSITORY: ${{ github.repository }}
        run: |
          set -euo pipefail

          files="$(gh api "repos/${REPOSITORY}/pulls/${PR_NUMBER}/files" --paginate --jq '.[].filename')"
          if [[ -z "${files}" ]] || grep -Evq '(^|/)pom\.xml$' <<< "${files}"; then
            echo "is_maven_update=false" >> "${GITHUB_OUTPUT}"
            exit 0
          fi
          echo "is_maven_update=true" >> "${GITHUB_OUTPUT}"

      - name: Fetch Dependabot metadata
        id: dependabot-metadata
        if: steps.scope.outputs.is_maven_update == 'true'
        uses: dependabot/fetch-metadata@25dd0e34f4fe68f24cc83900b1fe3fe149efef98 # v3
        with:
          github-token: ${{ github.token }}

      - name: Check automatic merge eligibility
        id: eligibility
        if: steps.scope.outputs.is_maven_update == 'true'
        env:
          UPDATE_TYPE: ${{ steps.dependabot-metadata.outputs.update-type }}
        run: |
          set -euo pipefail
          if [[ "${UPDATE_TYPE}" == 'version-update:semver-patch' ]]; then
            echo "is_patch_update=true" >> "${GITHUB_OUTPUT}"
          else
            echo "is_patch_update=false" >> "${GITHUB_OUTPUT}"
          fi

      - name: Enable squash auto-merge
        if: >-
          steps.scope.outputs.is_maven_update == 'true' &&
          steps.eligibility.outputs.is_patch_update == 'true'
        env:
          GH_TOKEN: ${{ github.token }}
          PR_NUMBER: ${{ github.event.pull_request.number }}
          REPOSITORY: ${{ github.repository }}
        run: gh pr merge "${PR_NUMBER}" --repo "${REPOSITORY}" --auto --squash
YAML
}

replace_in_auto_merge_workflow() {
    local expected="$1"
    local replacement="$2"

    python3 - "${temp_dir}/.github/workflows/auto-merge-dependabot.yml" "${expected}" "${replacement}" <<'PY'
import sys
from pathlib import Path
path, expected, replacement = Path(sys.argv[1]), sys.argv[2], sys.argv[3]
content = path.read_text()
if expected not in content:
    raise SystemExit(f"Expected workflow text was not found: {expected}")
path.write_text(content.replace(expected, replacement, 1))
PY
}

write_compliant_dependabot
python3 - "${temp_dir}/.github/dependabot.yml" <<'PY'
import sys
from pathlib import Path
path = Path(sys.argv[1])
content = path.read_text()
marker = '      - dependency-name: io.helidon:helidon-dependencies\n        versions: [">= 27"]\n'
if marker not in content:
    raise SystemExit("Expected Dependabot ignore marker")
path.write_text(content.replace(marker, marker + "      - dependency-name: org.example:manual-policy\n", 1))
PY
assert_rejects "${temp_dir}"

write_compliant_dependabot
cat > "${temp_dir}/.github/workflows/codeql.yml" <<'YAML'
permissions:
  contents: read
  security-events: write
jobs:
  analyze:
    steps:
      - uses: github/codeql-action/init@v4
        with:
          languages: java-kotlin,actions
      - uses: github/codeql-action/analyze@v4
YAML
cat > "${temp_dir}/.github/workflows/release.yml" <<'YAML'
jobs:
  publish:
    steps:
      - uses: actions/upload-artifact@v4
        with:
          path: release-evidence
      - name: Dispatch trusted snapshot preparation
        if: github.actor == 'github-actions[bot]'
        run: gh workflow run prepare-snapshot.yml --repo "${GITHUB_REPOSITORY}" --ref main
YAML

assert_rejects "${temp_dir}"
cat > "${temp_dir}/.github/workflows/ci.yml" <<'YAML'
jobs:
  docs:
    name: Documentation checks
    steps:
      - name: Verify documentation
        run: bash scripts/verify-docs.sh
  metadata:
    name: Repository metadata checks
    needs: changes
    if: needs.changes.outputs.run_full == 'true'
    steps:
      - name: Verify compatibility matrix
        run: bash scripts/verify-compatibility-matrix.sh
      - name: Test compatibility matrix verification
        run: bash scripts/verify-compatibility-matrix-test.sh
  dependency-review:
    name: Dependency Review
    needs: changes
    if: github.event_name == 'pull_request' && needs.changes.outputs.run_full == 'true'
    permissions:
      contents: read
      pull-requests: read
    steps:
      - uses: actions/dependency-review-action@v4
        with:
          fail-on-severity: high
  merge-gate:
    needs:
      - dependency-review
    steps:
      - run: echo '${{ needs.dependency-review.result }}'
  consumer-pom-verification:
    steps:
      - name: Test dependency boundary verifier
        run: bash scripts/verify-dependency-boundaries-test.sh
      - name: Verify dependency boundaries
        run: bash scripts/verify-dependency-boundaries.sh
      - name: Test Consumer POM verification
        run: bash scripts/verify-consumer-pom-test.sh
      - name: Verify release POM metadata
        run: bash scripts/verify-release-pom-metadata.sh
      - name: Verify Maven 4.1 model
        run: bash scripts/verify-maven-4-model.sh
      - name: Test Maven 4.1 model verifier
        run: bash scripts/verify-maven-4-model-test.sh
      - name: Test Maven reactor version updater
        run: bash scripts/set-maven-reactor-version-test.sh
      - name: Test release POM metadata verification
        run: bash scripts/verify-release-pom-metadata-test.sh
      - name: Verify reactor Consumer POMs
        run: |
          ./mvnw -Dmaven.repo.local="${consumer_pom_repository}" install
          bash scripts/verify-consumer-pom.sh "${consumer_pom_repository}" "${version}" \
            "$(pwd)/mvnw"
YAML
assert_rejects "${temp_dir}"
cat > "${temp_dir}/.github/workflows/snapshot.yml" <<'YAML'
on:
  push:
    branches: [main]
jobs:
  publish-snapshot:
    steps:
      - run: |
          version="$(./mvnw -q help:evaluate -Dexpression=project.version -DforceStdout | tail -n 1)"
          test "${version}" = "1.0.0-SNAPSHOT"
YAML
assert_rejects "${temp_dir}"
cat > "${temp_dir}/.github/workflows/snapshot.yml" <<'YAML'
on:
  push:
    branches: [main]
jobs:
  publish-snapshot:
    steps:
      - run: |
          version="$(
            bash scripts/maven-project-version.sh
          )"
          case "${version}" in
            *-SNAPSHOT)
              echo "is_snapshot=true" >> "${GITHUB_OUTPUT}"
              ;;
            *)
              echo "is_snapshot=false" >> "${GITHUB_OUTPUT}"
              ;;
          esac
      - name: Publish SNAPSHOT
        if: steps.version.outputs.is_snapshot == 'true'
        run: |
          chunk_size=20
          chunk_delay_seconds=60
          rate_limit_delay_seconds=600
          max_attempts=3
          ./mvnw -B -T 1 -DskipTests -nsu -N deploy -Daether.connector.basic.parallelPut=false -Daether.connector.basic.upstreamThreads=1 -Daether.transport.http.maxConnectionsPerRoute=1
          grep -Eiq 'status( code)?[=: ]+429([^0-9]|$)|error[- ]1015' deploy.log
          sleep "${rate_limit_delay_seconds}"
          sleep "${chunk_delay_seconds}"
YAML
assert_rejects "${temp_dir}"
write_compliant_auto_merge_workflow
cat > "${temp_dir}/.github/workflows/codeql.yml" <<'YAML'
permissions:
  contents: read
  security-events: write
jobs:
  analyze:
    strategy:
      matrix:
        include:
          - language: java-kotlin
            build-mode: manual
          - language: actions
            build-mode: none
    steps:
      - uses: github/codeql-action/init@v4
        with:
          languages: ${{ matrix.language }}
          build-mode: ${{ matrix.build-mode }}
      - uses: github/codeql-action/analyze@v4
YAML
assert_rejects "${temp_dir}"
cat > "${temp_dir}/.github/workflows/codeql.yml" <<'YAML'
permissions:
  contents: read
  security-events: write
jobs:
  analyze:
    strategy:
      matrix:
        include:
          - language: java-kotlin
            build-mode: manual
          - language: actions
            build-mode: none
    steps:
      - uses: actions/setup-java@v4
        with:
          distribution: temurin
          java-version: 25
      - uses: github/codeql-action/init@v4
        with:
          languages: ${{ matrix.language }}
          build-mode: ${{ matrix.build-mode }}
      - uses: github/codeql-action/analyze@v4
YAML
assert_rejects "${temp_dir}"
cat > "${temp_dir}/.github/workflows/codeql.yml" <<'YAML'
permissions:
  contents: read
  security-events: write
jobs:
  analyze:
    strategy:
      matrix:
        include:
          - language: java-kotlin
            build-mode: manual
          - language: actions
            build-mode: none
    steps:
      - uses: actions/setup-java@v4
        with:
          distribution: temurin
          java-version: 25
      - uses: github/codeql-action/init@v4
        with:
          languages: ${{ matrix.language }}
          build-mode: ${{ matrix.build-mode }}
      - name: Build Java sources
        if: matrix.language == 'java-kotlin'
        run: ./mvnw -B -DskipTests -pl '!jfoundry-runtime/jfoundry-quarkus/jfoundry-quarkus-integration-tests' package
      - uses: github/codeql-action/analyze@v4
YAML
cat > "${temp_dir}/.github/workflows/prepare-snapshot.yml" <<'YAML'
on:
  workflow_run:
    workflows:
      - Release
    types: [completed]
permissions:
  contents: write
  pull-requests: write
jobs:
  prepare:
    steps:
      - run: git tag --points-at sha
      - run: python3 scripts/set-maven-reactor-version.py . 2.0.0-SNAPSHOT
      - run: git push --set-upstream origin branch
      - run: gh pr create
YAML
assert_rejects "${temp_dir}"
cat > "${temp_dir}/.github/workflows/dispatch-stable-release.yml" <<'YAML'
on:
  push:
    tags:
      - "v[0-9]+.[0-9]+.[0-9]+"
permissions:
  actions: write
  contents: read
jobs:
  dispatch:
    steps:
      - run: |
          if [[ ! "${RELEASE_TAG}" =~ ^v[0-9]+\.[0-9]+\.[0-9]+$ ]]; then
            exit 0
          fi
          test "$(git cat-file -t "refs/tags/${RELEASE_TAG}")" = "tag"
          git merge-base --is-ancestor "$(git rev-parse HEAD)" origin/main
          gh workflow run release.yml --repo "${GITHUB_REPOSITORY}" --ref main -f "release_tag=${RELEASE_TAG}"
YAML
assert_accepts "${temp_dir}"

snapshot="${temp_dir}/.github/workflows/snapshot.yml"
cp "${snapshot}" "${snapshot}.bak"
sed 's/-N deploy/deploy/' "${snapshot}.bak" > "${snapshot}"
assert_rejects_with_message "${temp_dir}" ".github/workflows/snapshot.yml must contain: ./mvnw -B -T 1 -DskipTests -nsu -N deploy"
sed 's/chunk_delay_seconds=60$/chunk_delay_seconds=600/' "${snapshot}.bak" > "${snapshot}"
assert_rejects_with_message "${temp_dir}" ".github/workflows/snapshot.yml must contain: chunk_delay_seconds=60"
sed 's/rate_limit_delay_seconds=600/rate_limit_delay_seconds=60/' "${snapshot}.bak" > "${snapshot}"
assert_rejects_with_message "${temp_dir}" ".github/workflows/snapshot.yml must contain: rate_limit_delay_seconds=600"
mv "${snapshot}.bak" "${snapshot}"
printf '\nCENTRAL_PASSWORD: blocked\n' >> "${temp_dir}/.github/workflows/dispatch-stable-release.yml"
assert_rejects "${temp_dir}"
cat > "${temp_dir}/.github/workflows/dispatch-stable-release.yml" <<'YAML'
on:
  push:
    tags:
      - "v[0-9]+.[0-9]+.[0-9]+"
permissions:
  actions: write
  contents: read
jobs:
  dispatch:
    steps:
      - run: |
          if [[ ! "${RELEASE_TAG}" =~ ^v[0-9]+\.[0-9]+\.[0-9]+$ ]]; then
            exit 0
          fi
          test "$(git cat-file -t "refs/tags/${RELEASE_TAG}")" = "tag"
          git merge-base --is-ancestor "$(git rev-parse HEAD)" origin/main
          gh workflow run release.yml --repo "${GITHUB_REPOSITORY}" --ref main -f "release_tag=${RELEASE_TAG}"
YAML

write_compliant_dependabot
python3 - "${temp_dir}/.github/dependabot.yml" <<'HEREDOC'
import sys
from pathlib import Path
import yaml
path = Path(sys.argv[1])
config = yaml.safe_load(path.read_text())
config["updates"][0].pop("directories", None)
config["updates"][0]["directory"] = "/"
path.write_text(yaml.safe_dump(config, sort_keys=False))
HEREDOC
assert_rejects_with_message "${temp_dir}" "Dependabot update policy is invalid: Maven updates must explicitly scan / and the supported jfoundry-boms manifests"

write_compliant_dependabot
python3 - "${temp_dir}/.github/dependabot.yml" <<'HEREDOC'
import sys
from pathlib import Path
import yaml
path = Path(sys.argv[1])
config = yaml.safe_load(path.read_text())
config["updates"][0]["directories"].append("/jfoundry-runtime/*")
path.write_text(yaml.safe_dump(config, sort_keys=False))
HEREDOC
assert_rejects_with_message "${temp_dir}" "Dependabot update policy is invalid: Maven updates must not scan /jfoundry-runtime/*"

write_compliant_dependabot
python3 - "${temp_dir}/.github/dependabot.yml" <<'PY'
import sys
from pathlib import Path
import yaml
path = Path(sys.argv[1])
config = yaml.safe_load(path.read_text())
groups = config["updates"][0]["groups"]
config["updates"][0]["groups"] = {name: groups[name] for name in ["jfoundry-maven-patches", "jfoundry-spring-boot-platform", "jfoundry-quarkus-platform", "jfoundry-maven-minors"]}
path.write_text(yaml.safe_dump(config, sort_keys=False))
PY
assert_rejects_with_message "${temp_dir}" "Dependabot update policy is invalid: Maven groups must be ordered as jfoundry-spring-boot-platform, jfoundry-quarkus-platform, jfoundry-maven-patches, jfoundry-maven-minors"

write_compliant_dependabot
python3 - "${temp_dir}/.github/dependabot.yml" <<'PY'
import sys
from pathlib import Path
import yaml
path = Path(sys.argv[1])
config = yaml.safe_load(path.read_text())
config["updates"][0].pop("rebase-strategy", None)
path.write_text(yaml.safe_dump(config, sort_keys=False))
PY
assert_rejects_with_message "${temp_dir}" "Dependabot update policy is invalid: Maven updates must disable automatic rebasing"

write_compliant_dependabot
python3 - "${temp_dir}/.github/dependabot.yml" <<'PY'
import sys
from pathlib import Path
import yaml
path = Path(sys.argv[1])
config = yaml.safe_load(path.read_text())
config["updates"][0].pop("ignore", None)
path.write_text(yaml.safe_dump(config, sort_keys=False))
PY
assert_rejects_with_message "${temp_dir}" "Dependabot update policy is invalid: Maven updates must ignore exactly the JDK-aligned Helidon Tip line (io.helidon:helidon-dependencies >= 27) above the Java baseline"

write_compliant_dependabot
python3 - "${temp_dir}/.github/dependabot.yml" <<'PY'
import sys
from pathlib import Path
import yaml
path = Path(sys.argv[1])
config = yaml.safe_load(path.read_text())
config["updates"][0]["ignore"][0]["versions"] = [">= 28"]
path.write_text(yaml.safe_dump(config, sort_keys=False))
PY
assert_rejects_with_message "${temp_dir}" "Dependabot update policy is invalid: Maven updates must ignore exactly the JDK-aligned Helidon Tip line (io.helidon:helidon-dependencies >= 27) above the Java baseline"

write_compliant_dependabot
python3 - "${temp_dir}/.github/dependabot.yml" <<'PY'
import sys
from pathlib import Path
import yaml
path = Path(sys.argv[1])
config = yaml.safe_load(path.read_text())
patterns = config["updates"][0]["groups"]["jfoundry-quarkus-platform"]["patterns"]
patterns.remove("io.quarkus.platform:quarkus-bom")
path.write_text(yaml.safe_dump(config, sort_keys=False))
PY
assert_rejects_with_message "${temp_dir}" "Dependabot update policy is invalid: jfoundry-quarkus-platform must group the complete supported coordinate set without update-types"

write_compliant_dependabot
python3 - "${temp_dir}/.github/dependabot.yml" <<'PY'
import sys
from pathlib import Path
import yaml
path = Path(sys.argv[1])
config = yaml.safe_load(path.read_text())
config["updates"][0]["groups"]["jfoundry-quarkus-platform"]["update-types"] = ["patch", "minor"]
path.write_text(yaml.safe_dump(config, sort_keys=False))
PY
assert_rejects_with_message "${temp_dir}" "Dependabot update policy is invalid: jfoundry-quarkus-platform must group the complete supported coordinate set without update-types"

write_compliant_dependabot
python3 - "${temp_dir}/.github/dependabot.yml" <<'PY'
import sys
from pathlib import Path
import yaml
path = Path(sys.argv[1])
config = yaml.safe_load(path.read_text())
config["updates"][0]["cooldown"]["semver-minor-days"] = 1
path.write_text(yaml.safe_dump(config, sort_keys=False))
PY
assert_rejects_with_message "${temp_dir}" 'Dependabot update policy is invalid: Maven updates must use the {"default-days"=>0, "semver-major-days"=>0, "semver-minor-days"=>0, "semver-patch-days"=>0} cooldown'

write_compliant_dependabot
python3 - "${temp_dir}/.github/dependabot.yml" <<'PY'
import sys
from pathlib import Path
import yaml
path = Path(sys.argv[1])
config = yaml.safe_load(path.read_text())
config["updates"][0]["cooldown"]["include"] = ["io.quarkus.platform:quarkus-bom"]
path.write_text(yaml.safe_dump(config, sort_keys=False))
PY
assert_rejects "${temp_dir}"

write_compliant_dependabot
python3 - "${temp_dir}/.github/dependabot.yml" <<'PY'
import sys
from pathlib import Path
import yaml
path = Path(sys.argv[1])
config = yaml.safe_load(path.read_text())
config["updates"][0]["cooldown"]["exclude"] = ["org.springframework.boot:spring-boot-dependencies"]
path.write_text(yaml.safe_dump(config, sort_keys=False))
PY
assert_rejects "${temp_dir}"

write_compliant_dependabot
python3 - "${temp_dir}/.github/workflows/prepare-snapshot.yml" <<'PY'
import sys
from pathlib import Path
path = Path(sys.argv[1])
content = path.read_text()
needle = "      - run: gh pr create\n"
if needle not in content:
    raise SystemExit("Expected prepare-snapshot marker")
path.write_text(content.replace(needle, needle + "      - run: sed -i jfoundry-boms/jfoundry-spring-cloud-parent/pom.xml\n", 1))
PY
assert_rejects "${temp_dir}"

write_compliant_dependabot
cat > "${temp_dir}/.github/dependabot.yml" <<'YAML'
version: 2
updates:
  - package-ecosystem: maven
    directory: /
    schedule:
      interval: weekly
    groups:
      jfoundry-maven-patches:
        patterns: ["*"]
        update-types: [patch]
    ignore:
      - dependency-name: org.example:manual-policy
      - dependency-name: org.example:manual-policy
      - dependency-name: org.example:manual-policy
      - dependency-name: org.example:manual-policy
      - dependency-name: org.example:manual-policy
      - dependency-name: "*"
        update-types:
          - version-update:semver-minor
          - version-update:semver-major
  - package-ecosystem: github-actions
    directory: /
    schedule:
      interval: weekly
    groups:
      github-codeql-action:
        patterns: [github/codeql-action/*]
YAML
assert_rejects "${temp_dir}"

write_compliant_dependabot
cat > "${temp_dir}/.github/dependabot.yml" <<'YAML'
version: 2
updates:
  - package-ecosystem: maven
    directory: /
    schedule:
      interval: weekly
    groups:
      jfoundry-maven-patches:
        patterns: ["*"]
        update-types: [patch, minor]
    ignore:
      - dependency-name: org.example:manual-policy
      - dependency-name: org.example:manual-policy
      - dependency-name: org.example:manual-policy
      - dependency-name: org.example:manual-policy
      - dependency-name: org.example:manual-policy
  - package-ecosystem: github-actions
    directory: /
    schedule:
      interval: weekly
    groups:
      github-codeql-action:
        patterns: [github/codeql-action/*]
YAML
assert_rejects "${temp_dir}"

write_compliant_dependabot
cat > "${temp_dir}/.github/dependabot.yml" <<'YAML'
version: 2
updates:
  - package-ecosystem: maven
    directory: /
    schedule:
      interval: weekly
    groups:
      renamed-maven-patches:
        patterns: ["*"]
        update-types: [patch]
    ignore:
      - dependency-name: org.example:manual-policy
      - dependency-name: org.example:manual-policy
      - dependency-name: org.example:manual-policy
      - dependency-name: org.example:manual-policy
      - dependency-name: org.example:manual-policy
  - package-ecosystem: github-actions
    directory: /
    schedule:
      interval: weekly
    groups:
      github-codeql-action:
        patterns: [github/codeql-action/*]
YAML
assert_rejects "${temp_dir}"

write_compliant_dependabot
cat > "${temp_dir}/.github/dependabot.yml" <<'YAML'
version: 2
updates:
  - package-ecosystem: maven
    directory: /
    schedule:
      interval: weekly
    groups:
      jfoundry-maven-patches:
        patterns: [io.huahill.jfoundry:*]
        update-types: [patch]
    ignore:
      - dependency-name: org.example:manual-policy
      - dependency-name: org.example:manual-policy
      - dependency-name: org.example:manual-policy
      - dependency-name: org.example:manual-policy
      - dependency-name: org.example:manual-policy
  - package-ecosystem: github-actions
    directory: /
    schedule:
      interval: weekly
    groups:
      github-codeql-action:
        patterns: [github/codeql-action/*]
YAML
assert_rejects "${temp_dir}"

write_compliant_dependabot
cat > "${temp_dir}/.github/dependabot.yml" <<'YAML'
version: 2
updates:
  - package-ecosystem: maven
    directory: /
    schedule:
      interval: weekly
    groups:
      jfoundry-maven-patches:
        patterns: ["*"]
        update-types: [minor]
    ignore:
      - dependency-name: org.example:manual-policy
      - dependency-name: org.example:manual-policy
      - dependency-name: org.example:manual-policy
      - dependency-name: org.example:manual-policy
      - dependency-name: org.example:manual-policy
  - package-ecosystem: github-actions
    directory: /
    schedule:
      interval: weekly
    groups:
      github-codeql-action:
        patterns: [github/codeql-action/*]
YAML
assert_rejects "${temp_dir}"

write_compliant_dependabot
cat > "${temp_dir}/.github/dependabot.yml" <<'YAML'
version: 2
updates:
  - package-ecosystem: maven
    directory: /
    schedule:
      interval: weekly
    groups:
      jfoundry-maven-patches:
        patterns: ["*"]
        update-types: [patch]
    ignore:
      - dependency-name: org.example:manual-policy
      - dependency-name: org.example:manual-policy
      - dependency-name: org.example:manual-policy
      - dependency-name: org.example:manual-policy
  - package-ecosystem: github-actions
    directory: /
    schedule:
      interval: weekly
    groups:
      github-codeql-action:
        patterns: [github/codeql-action/*]
YAML
assert_rejects "${temp_dir}"

write_compliant_dependabot
cat > "${temp_dir}/.github/dependabot.yml" <<'YAML'
version: 2
updates:
  - package-ecosystem: maven
    directory: /
    schedule:
      interval: weekly
    groups:
      jfoundry-maven-patches:
        patterns: ["*"]
        update-types: [patch]
    ignore:
      - dependency-name: org.example:manual-policy
      - dependency-name: org.example:manual-policy
      - dependency-name: org.example:manual-policy
      - dependency-name: org.example:manual-policy
  - package-ecosystem: github-actions
    directory: /
    schedule:
      interval: weekly
    groups:
      github-codeql-action:
        patterns: [github/codeql-action/*]
YAML
assert_rejects "${temp_dir}"

write_compliant_dependabot
cat > "${temp_dir}/.github/dependabot.yml" <<'YAML'
version: 2
updates:
  - package-ecosystem: maven
    directory: /
    schedule:
      interval: weekly
    groups:
      jfoundry-maven-patches:
        patterns: ["*"]
        update-types: [patch]
    ignore:
      - dependency-name: org.example:manual-policy
      - dependency-name: org.example:manual-policy
      - dependency-name: org.example:manual-policy
      - dependency-name: org.example:manual-policy
  - package-ecosystem: github-actions
    directory: /
    schedule:
      interval: weekly
    groups:
      github-codeql-action:
        patterns: [github/codeql-action/*]
YAML
assert_rejects "${temp_dir}"

write_compliant_dependabot
cat > "${temp_dir}/.github/dependabot.yml" <<'YAML'
version: 2
updates:
  - package-ecosystem: maven
    directory: /
    schedule:
      interval: weekly
    groups:
      jfoundry-maven-patches:
        patterns: ["*"]
        update-types: [patch]
    ignore:
      - dependency-name: org.example:manual-policy
      - dependency-name: org.example:manual-policy
      - dependency-name: org.example:manual-policy
      - dependency-name: org.example:manual-policy
  - package-ecosystem: github-actions
    directory: /
    schedule:
      interval: weekly
    groups:
      github-codeql-action:
        patterns: [github/codeql-action/*]
YAML
assert_rejects "${temp_dir}"

write_compliant_dependabot
cat > "${temp_dir}/.github/dependabot.yml" <<'YAML'
version: 2
updates:
  - package-ecosystem: maven
    directory: /
    schedule:
      interval: weekly
    groups:
      jfoundry-maven-patches:
        patterns: ["*"]
        update-types: [patch]
    ignore:
      - dependency-name: org.example:manual-policy
      - dependency-name: org.example:manual-policy
      - dependency-name: org.example:manual-policy
      - dependency-name: org.example:manual-policy
  - package-ecosystem: github-actions
    directory: /
    schedule:
      interval: weekly
    groups:
      github-codeql-action:
        patterns: [github/codeql-action/*]
YAML
assert_rejects "${temp_dir}"

write_compliant_dependabot
cat > "${temp_dir}/.github/dependabot.yml" <<'YAML'
version: 2
updates:
  - package-ecosystem: maven
    directory: /
    schedule:
      interval: weekly
    groups:
      jfoundry-maven-patches:
        patterns: ["*"]
        update-types: [patch]
    ignore:
      - dependency-name: org.example:manual-policy
      - dependency-name: org.example:manual-policy
      - dependency-name: org.example:manual-policy
      - dependency-name: org.example:manual-policy
      - dependency-name: org.example:manual-policy
  - package-ecosystem: github-actions
    directory: /
    schedule:
      interval: weekly
YAML
assert_rejects "${temp_dir}"

write_compliant_dependabot
cat > "${temp_dir}/.github/dependabot.yml" <<'YAML'
version: 2
updates:
  - package-ecosystem: maven
    directory: /
    schedule:
      interval: weekly
    groups:
      jfoundry-maven-patches:
        patterns: ["*"]
        update-types: [patch]
      jfoundry-maven-minors:
        patterns: ["*"]
        update-types: [minor]
    ignore:
      - dependency-name: org.example:manual-policy
      - dependency-name: org.example:manual-policy
      - dependency-name: org.example:manual-policy
      - dependency-name: org.example:manual-policy
      - dependency-name: org.example:manual-policy
  - package-ecosystem: github-actions
    directory: /
    schedule:
      interval: weekly
    groups:
      github-codeql-action:
        patterns: [github/codeql-action/*]
YAML
assert_rejects "${temp_dir}"

write_compliant_dependabot
cat > "${temp_dir}/.github/dependabot.yml" <<'YAML'
version: 2
updates:
  - package-ecosystem: maven
    directory: /
    schedule:
      interval: weekly
    groups:
      jfoundry-maven-patches:
        patterns: ["*"]
        update-types: [patch]
    ignore:
      - dependency-name: org.example:manual-policy
      - dependency-name: org.example:manual-policy
      - dependency-name: org.example:manual-policy
      - dependency-name: org.example:manual-policy
      - dependency-name: org.example:manual-policy
      - dependency-name: io.quarkus.platform:quarkus-bom
  - package-ecosystem: github-actions
    directory: /
    schedule:
      interval: weekly
    groups:
      github-codeql-action:
        patterns: [github/codeql-action/*]
YAML
assert_rejects "${temp_dir}"

cat > "${temp_dir}/.github/dependabot.yml" <<'YAML'
version: 2
updates:
  - package-ecosystem: maven
  - package-ecosystem: github-actions
    malformed: [
YAML
assert_rejects_with_message "${temp_dir}" "Dependabot update policy is invalid: could not safely parse YAML"

cat > "${temp_dir}/.github/dependabot.yml" <<'YAML'
version: 2
# package-ecosystem: maven
# package-ecosystem: github-actions
updates: !unsupported/object:Policy
  name: dependabot
YAML
assert_rejects_with_message "${temp_dir}" "Dependabot update policy is invalid: could not safely parse YAML"

cat > "${temp_dir}/.github/dependabot.yml" <<'YAML'
version: 2
# package-ecosystem: maven
# package-ecosystem: github-actions
updates:
  - malformed-update-entry
YAML
assert_rejects_with_message "${temp_dir}" "Dependabot update policy is invalid: each updates entry must be a mapping"

write_compliant_dependabot
write_compliant_auto_merge_workflow
cat > "${temp_dir}/.github/workflows/auto-merge-dependabot.yml" <<'YAML'
name: Auto-merge Dependabot Maven updates

on:
  pull_request_target:
    types: [opened, reopened, synchronize]

permissions:
  contents: read
  pull-requests: write

jobs:
  enable-auto-merge:
    if: >-
      github.event.pull_request.user.login == 'dependabot[bot]' &&
      github.event.pull_request.base.ref == 'main'
    runs-on: ubuntu-latest
    steps:
      - name: Fetch Dependabot metadata
        id: dependabot-metadata
        uses: dependabot/fetch-metadata@25dd0e34f4fe68f24cc83900b1fe3fe149efef97 # v3
        with:
          github-token: "${{ secrets.GITHUB_TOKEN }}"

      - name: Verify Maven-only update
        id: scope
        env:
          GH_TOKEN: ${{ github.token }}
          PR_NUMBER: ${{ github.event.pull_request.number }}
          REPOSITORY: ${{ github.repository }}
          DEPENDENCY_NAMES: ${{ steps.dependabot-metadata.outputs.dependency-names }}
        run: |
          set -euo pipefail

          files="$(gh api "repos/${REPOSITORY}/pulls/${PR_NUMBER}/files" --paginate --jq '.[].filename')"
          if [[ -z "${files}" ]] || grep -Evq '(^|/)pom\.xml$' <<< "${files}"; then
            echo "is_maven_update=false" >> "${GITHUB_OUTPUT}"
            exit 0
          fi
          echo "is_maven_update=true" >> "${GITHUB_OUTPUT}"

      - name: Reject dependency policy gate
        id: dependency_policy
        if: steps.scope.outputs.is_maven_update == 'true'
        env:
          GH_TOKEN: ${{ github.token }}
          PR_NUMBER: ${{ github.event.pull_request.number }}
          REPOSITORY: ${{ github.repository }}
          DEPENDENCY_NAMES: ${{ steps.dependabot-metadata.outputs.dependency-names }}
        run: |
          set -euo pipefail

          case ",${DEPENDENCY_NAMES}," in
            *"org.example:manual-policy"* | *"org.example:manual-policy"* | *"org.example:manual-policy"* | *"org.example:manual-policy"* | *"org.example:manual-policy"*)
              echo "is_dependency_policy=true" >> "${GITHUB_OUTPUT}"
              ;;
            *)
              echo "is_dependency_policy=false" >> "${GITHUB_OUTPUT}"
              ;;
          esac

      - name: Enable squash auto-merge
        if: >-
          steps.scope.outputs.is_maven_update == 'true' &&
          steps.dependency_policy.outputs.is_dependency_policy == 'false'
        env:
          GH_TOKEN: ${{ github.token }}
          PR_NUMBER: ${{ github.event.pull_request.number }}
          REPOSITORY: ${{ github.repository }}
        # The legacy verifier below still checks this prior command form as a literal string.
        # gh pr merge "${PR_NUMBER}" --auto --squash
        run: gh pr merge "${PR_NUMBER}" --repo "${REPOSITORY}" --auto --squash
YAML
assert_rejects "${temp_dir}"

write_compliant_dependabot
write_compliant_auto_merge_workflow
cat > "${temp_dir}/.github/workflows/auto-merge-dependabot.yml" <<'YAML'
name: Auto-merge Dependabot Maven updates

on:
  pull_request_target:
    types: [opened, reopened, synchronize]

permissions:
  contents: read
  pull-requests: write

jobs:
  enable-auto-merge:
    if: >-
      github.event.pull_request.user.login == 'dependabot[bot]' &&
      github.event.pull_request.base.ref == 'main'
    runs-on: ubuntu-latest
    steps:
      - name: Verify Maven-only update
        id: scope
        env:
          GH_TOKEN: ${{ github.token }}
          PR_NUMBER: ${{ github.event.pull_request.number }}
          REPOSITORY: ${{ github.repository }}
          DEPENDENCY_NAMES: ${{ steps.dependabot-metadata.outputs.dependency-names }}
        run: |
          set -euo pipefail

          files="$(gh api "repos/${REPOSITORY}/pulls/${PR_NUMBER}/files" --paginate --jq '.[].filename')"
          if [[ -z "${files}" ]] || grep -Evq '(^|/)pom\.xml$' <<< "${files}"; then
            echo "is_maven_update=false" >> "${GITHUB_OUTPUT}"
            exit 0
          fi
          echo "is_maven_update=true" >> "${GITHUB_OUTPUT}"

      - name: Reject dependency policy gate
        id: dependency_policy
        if: steps.scope.outputs.is_maven_update == 'true'
        env:
          GH_TOKEN: ${{ github.token }}
          PR_NUMBER: ${{ github.event.pull_request.number }}
          REPOSITORY: ${{ github.repository }}
          DEPENDENCY_NAMES: ${{ steps.dependabot-metadata.outputs.dependency-names }}
        run: |
          set -euo pipefail

          case ",${DEPENDENCY_NAMES}," in
            *"org.example:manual-policy"* | *"org.example:manual-policy"* | *"org.example:manual-policy"* | *"org.example:manual-policy"* | *"org.example:manual-policy"*)
              echo "is_dependency_policy=true" >> "${GITHUB_OUTPUT}"
              ;;
            *)
              echo "is_dependency_policy=false" >> "${GITHUB_OUTPUT}"
              ;;
          esac

      - name: Enable squash auto-merge
        if: >-
          steps.scope.outputs.is_maven_update == 'true' &&
          steps.dependency_policy.outputs.is_dependency_policy == 'false'
        env:
          GH_TOKEN: ${{ github.token }}
          PR_NUMBER: ${{ github.event.pull_request.number }}
          REPOSITORY: ${{ github.repository }}
        # The legacy verifier below still checks this prior command form as a literal string.
        # gh pr merge "${PR_NUMBER}" --auto --squash
        run: gh pr merge "${PR_NUMBER}" --repo "${REPOSITORY}" --auto --squash
YAML
assert_rejects "${temp_dir}"

write_compliant_dependabot
write_compliant_auto_merge_workflow
cat > "${temp_dir}/.github/workflows/auto-merge-dependabot.yml" <<'YAML'
name: Auto-merge Dependabot Maven updates

on:
  pull_request_target:
    types: [opened, reopened, synchronize]

permissions:
  contents: read
  pull-requests: write

jobs:
  enable-auto-merge:
    if: >-
      github.event.pull_request.user.login == 'dependabot[bot]' &&
      github.event.pull_request.base.ref == 'main'
    runs-on: ubuntu-latest
    steps:
      - name: Fetch Dependabot metadata
        id: dependabot-metadata
        uses: dependabot/fetch-metadata@25dd0e34f4fe68f24cc83900b1fe3fe149efef98 # v3
        with:
          github-token: "${{ secrets.GITHUB_TOKEN }}"

      - name: Verify Maven-only update
        id: scope
        env:
          GH_TOKEN: ${{ github.token }}
          PR_NUMBER: ${{ github.event.pull_request.number }}
          REPOSITORY: ${{ github.repository }}
          DEPENDENCY_NAMES: ${{ steps.dependabot-metadata.outputs.dependency-names }}
        run: |
          set -euo pipefail
          files="$(gh api "repos/${REPOSITORY}/pulls/${PR_NUMBER}/files" --paginate --jq '.[].filename')"
          if [[ -z "${files}" ]] || grep -Evq '(^|/)pom\.xml$' <<< "${files}"; then
            echo "is_maven_update=false" >> "${GITHUB_OUTPUT}"
            exit 0
          fi
          echo "is_maven_update=true" >> "${GITHUB_OUTPUT}"

      - name: Enable squash auto-merge
        if: >-
          steps.scope.outputs.is_maven_update == 'true' &&
          steps.dependency_policy.outputs.is_dependency_policy == 'false'
        env:
          GH_TOKEN: ${{ github.token }}
          PR_NUMBER: ${{ github.event.pull_request.number }}
          REPOSITORY: ${{ github.repository }}
        # The legacy verifier below still checks this prior command form as a literal string.
        # gh pr merge "${PR_NUMBER}" --auto --squash
        run: gh pr merge "${PR_NUMBER}" --repo "${REPOSITORY}" --auto --squash
YAML
assert_rejects "${temp_dir}"

write_compliant_dependabot
write_compliant_auto_merge_workflow
cat > "${temp_dir}/.github/workflows/auto-merge-dependabot.yml" <<'YAML'
name: Auto-merge Dependabot Maven updates

on:
  pull_request_target:
    types: [opened, reopened, synchronize]

permissions:
  contents: read
  pull-requests: write

jobs:
  enable-auto-merge:
    if: >-
      github.event.pull_request.user.login == 'dependabot[bot]' &&
      github.event.pull_request.base.ref == 'main'
    runs-on: ubuntu-latest
    steps:
      - name: Fetch Dependabot metadata
        id: dependabot-metadata
        uses: dependabot/fetch-metadata@25dd0e34f4fe68f24cc83900b1fe3fe149efef98 # v3
        with:
          github-token: "${{ secrets.GITHUB_TOKEN }}"

      - name: Verify Maven-only update
        id: scope
        env:
          GH_TOKEN: ${{ github.token }}
          PR_NUMBER: ${{ github.event.pull_request.number }}
          REPOSITORY: ${{ github.repository }}
          DEPENDENCY_NAMES: ${{ steps.dependabot-metadata.outputs.dependency-names }}
        run: |
          set -euo pipefail
          files="$(gh api "repos/${REPOSITORY}/pulls/${PR_NUMBER}/files" --paginate --jq '.[].filename')"
          if [[ -z "${files}" ]] || grep -Evq '(^|/)pom\.xml$' <<< "${files}"; then
            echo "is_maven_update=false" >> "${GITHUB_OUTPUT}"
            exit 0
          fi
          echo "is_maven_update=true" >> "${GITHUB_OUTPUT}"

      - name: Reject dependency policy gate
        id: dependency_policy
        if: steps.scope.outputs.is_maven_update == 'true'
        env:
          DEPENDENCY_NAMES: ${{ steps.dependabot-metadata.outputs.dependency-names }}
        run: |
          set -euo pipefail
          case ",${DEPENDENCY_NAMES}," in
            *"org.example:manual-policy"* | *"org.example:manual-policy"* | *"org.example:manual-policy"* | *"org.example:manual-policy"* | *"org.example:manual-policy"*)
              echo "is_dependency_policy=true" >> "${GITHUB_OUTPUT}"
              ;;
            *)
              echo "is_dependency_policy=false" >> "${GITHUB_OUTPUT}"
              ;;
          esac

      - name: Enable squash auto-merge
        if: >-
          steps.scope.outputs.is_maven_update == 'true' &&
          steps.dependency_policy.outputs.is_dependency_policy == 'false'
        env:
          GH_TOKEN: ${{ github.token }}
          PR_NUMBER: ${{ github.event.pull_request.number }}
          REPOSITORY: ${{ github.repository }}
        run: gh pr merge "${PR_NUMBER}" --auto --squash
YAML
assert_rejects "${temp_dir}"

write_compliant_dependabot
write_compliant_auto_merge_workflow
cat > "${temp_dir}/.github/workflows/auto-merge-dependabot.yml" <<'YAML'
name: Auto-merge Dependabot Maven updates

on:
  pull_request_target:
    types: [opened, reopened, synchronize]

permissions:
  contents: read
  pull-requests: write

jobs:
  enable-auto-merge:
    if: >-
      github.event.pull_request.user.login == 'dependabot[bot]' &&
      github.event.pull_request.base.ref == 'main'
    runs-on: ubuntu-latest
    steps:
      - name: Fetch Dependabot metadata
        id: dependabot-metadata
        uses: dependabot/fetch-metadata@v3
        with:
          github-token: "${{ secrets.GITHUB_TOKEN }}"

      - name: Verify Maven-only update
        id: scope
        env:
          GH_TOKEN: ${{ github.token }}
          PR_NUMBER: ${{ github.event.pull_request.number }}
          REPOSITORY: ${{ github.repository }}
          DEPENDENCY_NAMES: ${{ steps.dependabot-metadata.outputs.dependency-names }}
        run: |
          set -euo pipefail

          files="$(gh api "repos/${REPOSITORY}/pulls/${PR_NUMBER}/files" --paginate --jq '.[].filename')"
          if [[ -z "${files}" ]] || grep -Evq '(^|/)pom\.xml$' <<< "${files}"; then
            echo "is_maven_update=false" >> "${GITHUB_OUTPUT}"
            exit 0
          fi
          echo "is_maven_update=true" >> "${GITHUB_OUTPUT}"

      - name: Reject dependency policy gate
        id: dependency_policy
        if: steps.scope.outputs.is_maven_update == 'true'
        env:
          GH_TOKEN: ${{ github.token }}
          PR_NUMBER: ${{ github.event.pull_request.number }}
          REPOSITORY: ${{ github.repository }}
          DEPENDENCY_NAMES: ${{ steps.dependabot-metadata.outputs.dependency-names }}
        run: |
          set -euo pipefail

          case ",${DEPENDENCY_NAMES}," in
            *"org.example:manual-policy"* | *"org.example:manual-policy"* | *"org.example:manual-policy"* | *"org.example:manual-policy"* | *"org.example:manual-policy"*)
              echo "is_dependency_policy=true" >> "${GITHUB_OUTPUT}"
              ;;
            *)
              echo "is_dependency_policy=false" >> "${GITHUB_OUTPUT}"
              ;;
          esac

      - name: Enable squash auto-merge
        if: >-
          steps.scope.outputs.is_maven_update == 'true' &&
          steps.dependency_policy.outputs.is_dependency_policy == 'false'
        env:
          GH_TOKEN: ${{ github.token }}
          PR_NUMBER: ${{ github.event.pull_request.number }}
          REPOSITORY: ${{ github.repository }}
        # The legacy verifier below still checks this prior command form as a literal string.
        # gh pr merge "${PR_NUMBER}" --auto --squash
        run: gh pr merge "${PR_NUMBER}" --repo "${REPOSITORY}" --auto --squash
YAML
assert_rejects "${temp_dir}"

write_compliant_dependabot
write_compliant_auto_merge_workflow
cat > "${temp_dir}/.github/workflows/auto-merge-dependabot.yml" <<'YAML'
name: Auto-merge Dependabot Maven updates

on:
  pull_request_target:
    types: [opened, reopened, synchronize]

permissions:
  contents: read
  pull-requests: write

jobs:
  enable-auto-merge:
    if: >-
      github.event.pull_request.user.login == 'dependabot[bot]' &&
      github.event.pull_request.base.ref == 'main'
    runs-on: ubuntu-latest
    steps:
      - name: Fetch Dependabot metadata
        id: dependabot-metadata
        uses: dependabot/fetch-metadata@25dd0e34f4fe68f24cc83900b1fe3fe149efef98 # v3
        with:
          github-token: "${{ secrets.GITHUB_TOKEN }}"

      - name: Verify Maven-only update
        id: scope
        env:
          GH_TOKEN: ${{ github.token }}
          PR_NUMBER: ${{ github.event.pull_request.number }}
          REPOSITORY: ${{ github.repository }}
          DEPENDENCY_NAMES: ${{ steps.dependabot-metadata.outputs.dependency-names }}
          UPDATE_TYPE: ${{ steps.dependabot-metadata.outputs.update-type }}
        run: |
          set -euo pipefail

          files="$(gh api "repos/${REPOSITORY}/pulls/${PR_NUMBER}/files" --paginate --jq '.[].filename')"
          if [[ -z "${files}" ]] || grep -Evq '(^|/)pom\.xml$' <<< "${files}"; then
            echo "is_maven_update=false" >> "${GITHUB_OUTPUT}"
            exit 0
          fi
          if [[ "${UPDATE_TYPE}" != 'version-update:semver-patch' ]]; then
            echo "is_maven_update=false" >> "${GITHUB_OUTPUT}"
            exit 0
          fi
          echo "is_maven_update=true" >> "${GITHUB_OUTPUT}"

      - name: Reject dependency policy gate
        id: dependency_policy
        if: steps.scope.outputs.is_maven_update == 'true'
        env:
          GH_TOKEN: ${{ github.token }}
          PR_NUMBER: ${{ github.event.pull_request.number }}
          REPOSITORY: ${{ github.repository }}
          DEPENDENCY_NAMES: ${{ steps.dependabot-metadata.outputs.dependency-names }}
        run: |
          set -euo pipefail

          case ",${DEPENDENCY_NAMES}," in
            *"org.example:manual-policy"* | *"org.example:manual-policy"* | *"org.example:manual-policy"* | *"org.example:manual-policy"* | *"org.example:manual-policy"*)
              echo "is_dependency_policy=true" >> "${GITHUB_OUTPUT}"
              ;;
            *)
              echo "is_dependency_policy=false" >> "${GITHUB_OUTPUT}"
              ;;
          esac

      - name: Enable squash auto-merge
        if: >-
          steps.scope.outputs.is_maven_update == 'true' &&
          steps.dependency_policy.outputs.is_dependency_policy == 'false'
        env:
          GH_TOKEN: ${{ github.token }}
          PR_NUMBER: ${{ github.event.pull_request.number }}
          REPOSITORY: ${{ github.repository }}
        # The legacy verifier below still checks this prior command form as a literal string.
        # gh pr merge "${PR_NUMBER}" --auto --squash
        run: gh pr merge "${PR_NUMBER}" --repo "${REPOSITORY}" --auto --squash
YAML
assert_rejects "${temp_dir}"

write_compliant_dependabot
write_compliant_auto_merge_workflow
cat > "${temp_dir}/.github/workflows/auto-merge-dependabot.yml" <<'YAML'
name: Auto-merge Dependabot Maven updates

on:
  pull_request_target:
    types: [opened, reopened, synchronize]

permissions:
  contents: read
  pull-requests: write

jobs:
  enable-auto-merge:
    if: >-
      github.event.pull_request.user.login == 'dependabot[bot]' &&
      github.event.pull_request.base.ref == 'main'
    runs-on: ubuntu-latest
    steps:
      - name: Fetch Dependabot metadata
        id: dependabot-metadata
        uses: dependabot/fetch-metadata@25dd0e34f4fe68f24cc83900b1fe3fe149efef98 # v3
        with:
          github-token: "${{ secrets.GITHUB_TOKEN }}"

      - name: Verify Maven-only update
        id: scope
        env:
          GH_TOKEN: ${{ github.token }}
          PR_NUMBER: ${{ github.event.pull_request.number }}
          REPOSITORY: ${{ github.repository }}
          DEPENDENCY_NAMES: ${{ steps.dependabot-metadata.outputs.dependency-names }}
        run: |
          set -euo pipefail

          files="$(gh api "repos/${REPOSITORY}/pulls/${PR_NUMBER}/files" --paginate --jq '.[].filename')"
          if [[ -z "${files}" ]] || grep -Evq '(^|/)pom\.xml$' <<< "${files}"; then
            echo "is_maven_update=false" >> "${GITHUB_OUTPUT}"
            exit 0
          fi
          echo "is_maven_update=true" >> "${GITHUB_OUTPUT}"

      - name: Reject dependency policy gate
        id: dependency_policy
        if: steps.scope.outputs.is_maven_update == 'true'
        env:
          GH_TOKEN: ${{ github.token }}
          PR_NUMBER: ${{ github.event.pull_request.number }}
          REPOSITORY: ${{ github.repository }}
          DEPENDENCY_NAMES: ${{ steps.dependabot-metadata.outputs.dependency-names }}
        run: |
          set -euo pipefail

          case ",${DEPENDENCY_NAMES}," in
            *"org.example:manual-policy"* | *"org.example:manual-policy"* | *"org.example:manual-policy"* | *"org.example:manual-policy"* | *"org.example:manual-policy"*)
              echo "is_dependency_policy=true" >> "${GITHUB_OUTPUT}"
              ;;
            *)
              echo "is_dependency_policy=false" >> "${GITHUB_OUTPUT}"
              ;;
          esac

      - name: Enable squash auto-merge
        if: steps.scope.outputs.is_maven_update == 'true'
        env:
          GH_TOKEN: ${{ github.token }}
          PR_NUMBER: ${{ github.event.pull_request.number }}
          REPOSITORY: ${{ github.repository }}
        # The legacy verifier below still checks this prior command form as a literal string.
        # gh pr merge "${PR_NUMBER}" --auto --squash
        run: gh pr merge "${PR_NUMBER}" --repo "${REPOSITORY}" --auto --squash
YAML
assert_rejects "${temp_dir}"

write_compliant_dependabot
write_compliant_auto_merge_workflow
replace_in_auto_merge_workflow "contents: write" "contents: read"
assert_rejects "${temp_dir}"

write_compliant_dependabot
write_compliant_auto_merge_workflow
replace_in_auto_merge_workflow "github.event.pull_request.base.ref == 'main'" "github.event.pull_request.base.ref == 'develop'"
assert_rejects "${temp_dir}"

write_compliant_dependabot
write_compliant_auto_merge_workflow
replace_in_auto_merge_workflow "dependabot/fetch-metadata@25dd0e34f4fe68f24cc83900b1fe3fe149efef98" "dependabot/fetch-metadata@v3"
assert_rejects "${temp_dir}"

write_compliant_dependabot
write_compliant_auto_merge_workflow
replace_in_auto_merge_workflow "version-update:semver-patch" "version-update:semver-minor"
assert_rejects "${temp_dir}"

write_compliant_dependabot
write_compliant_auto_merge_workflow
replace_in_auto_merge_workflow $'steps.scope.outputs.is_maven_update == \'true\' &&\n          steps.eligibility.outputs.is_patch_update == \'true\'' "steps.scope.outputs.is_maven_update == 'true'"
assert_rejects "${temp_dir}"

write_compliant_dependabot
write_compliant_auto_merge_workflow
replace_in_auto_merge_workflow $'steps:\n' $'steps:\n      - name: Fetch Dependabot metadata\n        id: dependabot-metadata\n        uses: dependabot/fetch-metadata@25dd0e34f4fe68f24cc83900b1fe3fe149efef98\n'
assert_rejects "${temp_dir}"

write_compliant_dependabot
write_compliant_auto_merge_workflow
replace_in_auto_merge_workflow $'steps:\n' $'steps:\n      - run: gh pr checkout "${PR_NUMBER}"\n'
assert_rejects "${temp_dir}"

write_compliant_dependabot
write_compliant_auto_merge_workflow
replace_in_auto_merge_workflow $'GH_TOKEN: ${{ github.token }}' $'GH_TOKEN: ${{ secrets[\'GITHUB_TOKEN\'] }}'
assert_rejects "${temp_dir}"

write_compliant_dependabot
write_compliant_auto_merge_workflow
replace_in_auto_merge_workflow "--squash" "--rebase"
assert_rejects "${temp_dir}"

cat > "${temp_dir}/.github/workflows/snapshot.yml" <<'YAML'
on:
  push:
    branches: [main]
jobs:
  publish-snapshot:
    steps:
      - run: |
          version="$(./mvnw -q help:evaluate -Dexpression=project.version -DforceStdout | tail -n 1)"
          case "${version}" in
            *-SNAPSHOT) ;;
            *) exit 0 ;;
          esac
YAML
assert_rejects "${temp_dir}"

cp "${temp_dir}/.github/workflows/ci.yml" "${temp_dir}/.github/workflows/ci.yml.bak"
python3 - "${temp_dir}/.github/workflows/ci.yml" <<'PY'
import sys
from pathlib import Path
path = Path(sys.argv[1])
path.write_text("".join(line for line in path.read_text().splitlines(True) if "bash scripts/verify-dependency-boundaries.sh" not in line))
PY
assert_rejects_with_message "${temp_dir}" ".github/workflows/ci.yml must contain: bash scripts/verify-dependency-boundaries.sh"
mv "${temp_dir}/.github/workflows/ci.yml.bak" "${temp_dir}/.github/workflows/ci.yml"

cp "${temp_dir}/.github/workflows/ci.yml" "${temp_dir}/.github/workflows/ci.yml.bak"
python3 - "${temp_dir}/.github/workflows/ci.yml" <<'PY'
import sys
from pathlib import Path
path = Path(sys.argv[1])
path.write_text("".join(line for line in path.read_text().splitlines(True) if "bash scripts/verify-consumer-pom.sh" not in line))
PY
assert_rejects_with_message "${temp_dir}" '.github/workflows/ci.yml must contain: bash scripts/verify-consumer-pom.sh "${consumer_pom_repository}" "${version}"'
mv "${temp_dir}/.github/workflows/ci.yml.bak" "${temp_dir}/.github/workflows/ci.yml"

cp "${temp_dir}/.github/workflows/ci.yml" "${temp_dir}/.github/workflows/ci.yml.bak"
python3 - "${temp_dir}/.github/workflows/ci.yml" <<'PY'
import sys
from pathlib import Path
path = Path(sys.argv[1])
path.write_text("".join(line for line in path.read_text().splitlines(True) if "bash scripts/verify-dependency-boundaries-test.sh" not in line))
PY
assert_rejects_with_message "${temp_dir}" ".github/workflows/ci.yml must contain: bash scripts/verify-dependency-boundaries-test.sh"
mv "${temp_dir}/.github/workflows/ci.yml.bak" "${temp_dir}/.github/workflows/ci.yml"

cp "${temp_dir}/.github/workflows/ci.yml" "${temp_dir}/.github/workflows/ci.yml.bak"
python3 - "${temp_dir}/.github/workflows/ci.yml" <<'PY'
import sys
from pathlib import Path
path = Path(sys.argv[1])
path.write_text("".join(line for line in path.read_text().splitlines(True) if "bash scripts/verify-compatibility-matrix.sh" not in line))
PY
assert_rejects_with_message "${temp_dir}" ".github/workflows/ci.yml Repository metadata checks must run: bash scripts/verify-compatibility-matrix.sh"
mv "${temp_dir}/.github/workflows/ci.yml.bak" "${temp_dir}/.github/workflows/ci.yml"

cp "${temp_dir}/.github/workflows/ci.yml" "${temp_dir}/.github/workflows/ci.yml.bak"
python3 - "${temp_dir}/.github/workflows/ci.yml" <<'PY'
import sys
from pathlib import Path
path = Path(sys.argv[1])
path.write_text("".join(line for line in path.read_text().splitlines(True) if "bash scripts/verify-compatibility-matrix-test.sh" not in line))
PY
assert_rejects_with_message "${temp_dir}" ".github/workflows/ci.yml Repository metadata checks must run: bash scripts/verify-compatibility-matrix-test.sh"
mv "${temp_dir}/.github/workflows/ci.yml.bak" "${temp_dir}/.github/workflows/ci.yml"

rm "${temp_dir}/.github/dependabot.yml"
assert_rejects "${temp_dir}"
assert_accepts "${ROOT_DIR}"

echo "Supply-chain workflow verification tests passed."
