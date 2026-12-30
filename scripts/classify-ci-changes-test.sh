#!/usr/bin/env bash

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
source "${SCRIPT_DIR}/classify-ci-changes.sh"

assert_classification() {
    local event_name="$1"
    local paths="$2"
    local expected="$3"
    local actual
    actual="$(printf '%s\n' "${paths}" | classify_ci_changes "${event_name}")"
    if [[ "${actual}" != "${expected}" ]]; then
        echo "Classification mismatch for event=${event_name}, paths=${paths}" >&2
        echo "--- expected ---" >&2
        echo "${expected}" >&2
        echo "--- actual ---" >&2
        echo "${actual}" >&2
        exit 1
    fi
}

# 1. Docs-only PR skips all code scopes
assert_classification "pull_request" $'README.md\nCHANGELOG.md\ndocs/guide.md\nskills/a/SKILL.md' \
$'run_full=false\nrun_spring=false\nrun_spring_mybatis_plus=false\nrun_spring_jpa=false\nrun_quarkus=false\nrun_helidon=false\nrun_redisson=false'

# 2. Workflow core/jdbc PR runs Spring/Quarkus/Helidon + MyBatis/JPA, skips Redisson
assert_classification "pull_request" $'CHANGELOG.md\njfoundry-core/jfoundry-application/jfoundry-workflow-engine/src/main/java/WorkflowEngine.java\njfoundry-core/jfoundry-infrastructure/jfoundry-workflow-jdbc/src/main/java/JdbcWorkflowStore.java' \
$'run_full=true\nrun_spring=true\nrun_spring_mybatis_plus=true\nrun_spring_jpa=true\nrun_quarkus=true\nrun_helidon=true\nrun_redisson=false'

# 3. Redisson-only PR runs only Redisson scope
assert_classification "pull_request" $'jfoundry-integrations/jfoundry-lock-redisson/src/main/java/RedissonLock.java' \
$'run_full=true\nrun_spring=false\nrun_spring_mybatis_plus=false\nrun_spring_jpa=false\nrun_quarkus=false\nrun_helidon=false\nrun_redisson=true'

# 4. Quarkus-only runtime PR runs only Quarkus scope
assert_classification "pull_request" $'jfoundry-runtime/jfoundry-quarkus/runtime/jfoundry-workflow-jpa-quarkus-runtime/src/main/java/A.java' \
$'run_full=true\nrun_spring=false\nrun_spring_mybatis_plus=false\nrun_spring_jpa=false\nrun_quarkus=true\nrun_helidon=false\nrun_redisson=false'

# 5. Helidon-only runtime PR runs only Helidon scope
assert_classification "pull_request" $'jfoundry-runtime/jfoundry-helidon/jfoundry-workflow-jpa-helidon/src/main/java/B.java' \
$'run_full=true\nrun_spring=false\nrun_spring_mybatis_plus=false\nrun_spring_jpa=false\nrun_quarkus=false\nrun_helidon=true\nrun_redisson=false'

# 6. MyBatis-Plus PR runs only Spring + Spring MyBatis-Plus scopes
assert_classification "pull_request" $'jfoundry-integrations/jfoundry-persistence-mybatis-plus/src/main/java/Repo.java' \
$'run_full=true\nrun_spring=true\nrun_spring_mybatis_plus=true\nrun_spring_jpa=false\nrun_quarkus=false\nrun_helidon=false\nrun_redisson=false'

# 7. Root POM / shared core PR runs all scopes conservatively
assert_classification "pull_request" $'pom.xml' \
$'run_full=true\nrun_spring=true\nrun_spring_mybatis_plus=true\nrun_spring_jpa=true\nrun_quarkus=true\nrun_helidon=true\nrun_redisson=true'

# 8. Push to main always runs all scopes for any code change
assert_classification "push" $'jfoundry-runtime/jfoundry-helidon/jfoundry-workflow-jpa-helidon/src/main/java/B.java' \
$'run_full=true\nrun_spring=true\nrun_spring_mybatis_plus=true\nrun_spring_jpa=true\nrun_quarkus=true\nrun_helidon=true\nrun_redisson=true'

# 9. workflow_dispatch always runs full matrix
assert_classification "workflow_dispatch" $'' \
$'run_full=true\nrun_spring=true\nrun_spring_mybatis_plus=true\nrun_spring_jpa=true\nrun_quarkus=true\nrun_helidon=true\nrun_redisson=true'

echo "CI change classification tests passed."
