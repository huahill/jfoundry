#!/usr/bin/env bash

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
CHECKER="${SCRIPT_DIR}/VerifyDependencyBoundaries.java"
FIXTURE_ROOT="$(mktemp -d)"
trap 'rm -rf "${FIXTURE_ROOT}"' EXIT

write_pom() {
    local relative_path="$1"
    local body="$2"
    local pom="${FIXTURE_ROOT}/${relative_path}/pom.xml"
    mkdir -p "$(dirname "${pom}")"
    cat >"${pom}" <<EOF
<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0">
    <modelVersion>4.0.0</modelVersion>
    <groupId>fixture</groupId>
    <artifactId>fixture</artifactId>
${body}
</project>
EOF
}

expect_rejected() {
    local name="$1"
    local expected_output="${2:-${name}}"
    local output
    if output="$(java "${CHECKER}" "${FIXTURE_ROOT}" 2>&1)"; then
        echo "Expected ${name} fixture to be rejected." >&2
        exit 1
    fi
    if [[ "${output}" != *"${expected_output}"* ]]; then
        echo "${name} fixture did not produce ${expected_output}:" >&2
        echo "${output}" >&2
        exit 1
    fi
}

expect_allowed() {
    local name="$1"
    local output
    if ! output="$(java "${CHECKER}" "${FIXTURE_ROOT}" 2>&1)"; then
        echo "Expected ${name} fixture to be allowed:" >&2
        echo "${output}" >&2
        exit 1
    fi
}

write_pom "jfoundry-core/jfoundry-infrastructure/invalid-spring" '
    <dependencies>
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot</artifactId>
        </dependency>
    </dependencies>'
expect_rejected "invalid-spring"

rm -rf "${FIXTURE_ROOT}/jfoundry-core/jfoundry-infrastructure/invalid-spring"
write_pom "jfoundry-core/jfoundry-infrastructure/invalid-spring-test" '
    <dependencies>
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-test</artifactId>
            <scope>test</scope>
        </dependency>
    </dependencies>'
expect_rejected "invalid-spring-test"

rm -rf "${FIXTURE_ROOT}/jfoundry-core/jfoundry-infrastructure/invalid-spring-test"
write_pom "jfoundry-boms/jfoundry-foundation-dependencies/invalid-foundation" '
    <dependencyManagement>
        <dependencies>
            <dependency>
                <groupId>com.baomidou</groupId>
                <artifactId>mybatis-plus-spring-boot4-starter</artifactId>
                <version>1.0.0</version>
            </dependency>
        </dependencies>
    </dependencyManagement>'
expect_rejected "invalid-foundation"

rm -rf "${FIXTURE_ROOT}/jfoundry-boms/jfoundry-foundation-dependencies/invalid-foundation"
write_pom "jfoundry-runtime/jfoundry-spring/runtime/invalid-quarkus" '
    <dependencies>
        <dependency>
            <groupId>io.quarkus</groupId>
            <artifactId>quarkus-arc</artifactId>
        </dependency>
    </dependencies>'
expect_rejected "invalid-quarkus"

rm -rf "${FIXTURE_ROOT}/jfoundry-runtime/jfoundry-spring/runtime/invalid-quarkus"
write_pom "jfoundry-runtime/jfoundry-jakarta/invalid-quarkus" '
    <dependencies>
        <dependency>
            <groupId>io.quarkus</groupId>
            <artifactId>quarkus-arc</artifactId>
        </dependency>
    </dependencies>'
expect_rejected "invalid-jakarta-quarkus" "jakarta-cross-runtime-dependency"

rm -rf "${FIXTURE_ROOT}/jfoundry-runtime/jfoundry-jakarta/invalid-quarkus"
write_pom "jfoundry-runtime/jfoundry-jakarta/allowed-jta" '
    <dependencies>
        <dependency>
            <groupId>jakarta.transaction</groupId>
            <artifactId>jakarta.transaction-api</artifactId>
        </dependency>
    </dependencies>'
expect_allowed "allowed-jakarta-jta"

rm -rf "${FIXTURE_ROOT}/jfoundry-runtime/jfoundry-jakarta/allowed-jta"
write_pom "jfoundry-boms/jfoundry-spring-boot-dependencies" '
    <dependencyManagement>
        <dependencies>
            <dependency>
                <groupId>io.quarkus.platform</groupId>
                <artifactId>quarkus-bom</artifactId>
                <version>1.0.0</version>
                <type>pom</type>
                <scope>import</scope>
            </dependency>
        </dependencies>
    </dependencyManagement>'
expect_rejected "invalid-bom-quarkus" "spring-cross-runtime-dependency"

rm -rf "${FIXTURE_ROOT}/jfoundry-boms/jfoundry-spring-boot-dependencies"
write_pom "jfoundry-boms/jfoundry-spring-boot-dependencies" '
    <dependencyManagement>
        <dependencies>
            <dependency>
                <groupId>io.github.huahill</groupId>
                <artifactId>jfoundry-foundation-dependencies</artifactId>
                <version>1.0.0</version>
                <type>pom</type>
                <scope>import</scope>
            </dependency>
        </dependencies>
    </dependencyManagement>'
expect_rejected "invalid-foundation-import" "runtime-bom-import"

rm -rf "${FIXTURE_ROOT}/jfoundry-boms/jfoundry-spring-boot-dependencies"
write_pom "jfoundry-boms/jfoundry-spring-boot-dependencies" '
    <dependencyManagement>
        <dependencies>
            <dependency>
                <groupId>io.github.huahill</groupId>
                <artifactId>jfoundry-dependencies</artifactId>
                <version>1.0.0</version>
                <type>pom</type>
                <scope>import</scope>
            </dependency>
        </dependencies>
    </dependencyManagement>'
expect_allowed "allowed-aggregate-import"

rm -rf "${FIXTURE_ROOT}/jfoundry-boms/jfoundry-spring-boot-dependencies"
write_pom "jfoundry-runtime/jfoundry-spring/jfoundry-spring-integration-tests/invalid-helidon-test" '
    <dependencies>
        <dependency>
            <groupId>io.helidon.microprofile.bundles</groupId>
            <artifactId>helidon-microprofile</artifactId>
            <scope>test</scope>
        </dependency>
    </dependencies>'
expect_rejected "invalid-helidon-test"

rm -rf "${FIXTURE_ROOT}/jfoundry-runtime/jfoundry-spring/jfoundry-spring-integration-tests/invalid-helidon-test"
write_pom "jfoundry-runtime/jfoundry-spring/jfoundry-spring-integration-tests/allowed-spring-test" '
    <dependencies>
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-test</artifactId>
            <scope>test</scope>
        </dependency>
    </dependencies>'
expect_allowed "allowed-spring-test"

rm -rf "${FIXTURE_ROOT}/jfoundry-runtime/jfoundry-spring/jfoundry-spring-integration-tests/allowed-spring-test"
write_pom "jfoundry-core/jfoundry-infrastructure/invalid-orm" '
    <dependencies>
        <dependency>
            <groupId>io.github.huahill</groupId>
            <artifactId>jfoundry-persistence-mybatis-plus</artifactId>
            <scope>test</scope>
        </dependency>
    </dependencies>'
expect_rejected "invalid-orm" "core-orm-dependency"
rm -rf "${FIXTURE_ROOT}/jfoundry-core/jfoundry-infrastructure/invalid-orm"

write_pom "jfoundry-testing/invalid-spring" '
    <dependencies>
        <dependency>
            <groupId>org.springframework</groupId>
            <artifactId>spring-context</artifactId>
        </dependency>
    </dependencies>'
expect_rejected "invalid-spring" "core-runtime-dependency"
rm -rf "$FIXTURE_ROOT/jfoundry-testing/invalid-spring"

write_pom "jfoundry-core/invalid-test-support" '
    <dependencies>
        <dependency>
            <groupId>io.github.huahill</groupId>
            <artifactId>jfoundry-test-support</artifactId>
        </dependency>
    </dependencies>'
expect_rejected "invalid-test-support" "test-support-scope"
rm -rf "$FIXTURE_ROOT/jfoundry-core/invalid-test-support"

write_pom "jfoundry-core/invalid-jdbc-tck" '
    <dependencies>
        <dependency>
            <groupId>io.github.huahill</groupId>
            <artifactId>jfoundry-jdbc-tck</artifactId>
        </dependency>
    </dependencies>'
expect_rejected "invalid-jdbc-tck" "test-support-scope"
rm -rf "$FIXTURE_ROOT/jfoundry-core/invalid-jdbc-tck"

write_pom "jfoundry-integrations/allowed-jpa-api" '
    <dependencies>
        <dependency>
            <groupId>jakarta.persistence</groupId>
            <artifactId>jakarta.persistence-api</artifactId>
        </dependency>
    </dependencies>'
expect_allowed "allowed-jpa-api"

rm -rf "${FIXTURE_ROOT}/jfoundry-integrations/allowed-jpa-api"
write_pom "jfoundry-boms/jfoundry-foundation-dependencies/allowed-mybatis" '
    <dependencyManagement>
        <dependencies>
            <dependency>
                <groupId>com.baomidou</groupId>
                <artifactId>mybatis-plus-core</artifactId>
                <version>1.0.0</version>
            </dependency>
        </dependencies>
    </dependencyManagement>'
expect_allowed "allowed-mybatis"

echo "Dependency boundary fixture tests passed."
