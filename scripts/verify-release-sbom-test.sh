#!/usr/bin/env bash

set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
VERIFY_SCRIPT="${ROOT_DIR}/scripts/verify-release-sbom.sh"

assert_accepts() {
    if ! bash "${VERIFY_SCRIPT}" "$1"; then
        echo "Expected SBOM verification to succeed for $1." >&2
        exit 1
    fi
}

assert_rejects() {
    if bash "${VERIFY_SCRIPT}" "$1" >/dev/null 2>&1; then
        echo "Expected SBOM verification to reject $1." >&2
        exit 1
    fi
}

temp_dir="$(mktemp -d)"
trap 'rm -rf "${temp_dir}"' EXIT

safe_pom="${temp_dir}/safe-pom.xml"
cat > "${safe_pom}" <<'XML'
<project>
  <profiles>
    <profile>
      <id>release</id>
      <build>
        <plugins>
          <plugin>
            <groupId>org.cyclonedx</groupId>
            <artifactId>cyclonedx-maven-plugin</artifactId>
            <executions>
              <execution>
                <phase>package</phase>
                <goals><goal>makeAggregateBom</goal></goals>
              </execution>
            </executions>
            <configuration>
              <outputFormat>all</outputFormat>
              <includeTestScope>false</includeTestScope>
              <skipNotDeployed>false</skipNotDeployed>
              <excludeArtifactId>
                <artifactId>jfoundry-spring-integration-tests</artifactId>
                <artifactId>jfoundry-quarkus-integration-tests</artifactId>
                <artifactId>jfoundry-helidon-integration-tests</artifactId>
              </excludeArtifactId>
            </configuration>
          </plugin>
        </plugins>
      </build>
    </profile>
  </profiles>
</project>
XML

unsafe_pom="${temp_dir}/unsafe-pom.xml"
cat > "${unsafe_pom}" <<'XML'
<project><build><plugins><plugin><artifactId>cyclonedx-maven-plugin</artifactId></plugin></plugins></build></project>
XML

assert_rejects "${unsafe_pom}"
assert_accepts "${safe_pom}"
sed '/skipNotDeployed/d' "${safe_pom}" > "${unsafe_pom}"
assert_rejects "${unsafe_pom}"
assert_accepts "${ROOT_DIR}/pom.xml"

verify_output() {
    python3 "${ROOT_DIR}/scripts/verify-release-sbom.py" "${temp_dir}" "$1"
}

expect_invalid_output() {
    if verify_output "$1" > /dev/null 2>&1; then
        echo "Expected invalid release SBOM to be rejected." >&2
        exit 1
    fi
}

expect_invalid_output 1.0.0
cat > "${temp_dir}/bom.json" <<'JSON'
{
  "bomFormat": "CycloneDX", "specVersion": "1.6",
  "metadata": {"component": {"group": "io.github.huahill", "name": "jfoundry-parent", "version": "1.0.0"}},
  "components": [{"group": "io.github.huahill", "name": "jfoundry-domain-core", "version": "1.0.0"}]
}
JSON
expect_invalid_output 1.0.0
cat > "${temp_dir}/bom.xml" <<'XML'
<bom xmlns="http://cyclonedx.org/schema/bom/1.6">
  <metadata><component><group>io.github.huahill</group><name>jfoundry-parent</name><version>1.0.0</version></component></metadata>
  <components><component><group>io.github.huahill</group><name>jfoundry-domain-core</name><version>1.0.0</version></component></components>
</bom>
XML
verify_output 1.0.0
expect_invalid_output 1.0.1
sed 's/jfoundry-domain-core/jfoundry-other/' "${temp_dir}/bom.xml" > "${temp_dir}/different.xml"
mv "${temp_dir}/different.xml" "${temp_dir}/bom.xml"
expect_invalid_output 1.0.0

echo "Release SBOM verification tests passed."
