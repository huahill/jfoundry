#!/usr/bin/env bash

set -euo pipefail

classify_ci_changes() {
    local event_name="${1:-pull_request}"

    local run_full="false"
    local run_spring="false"
    local run_spring_mybatis_plus="false"
    local run_spring_jpa="false"
    local run_quarkus="false"
    local run_helidon="false"
    local run_redisson="false"

    enable_all_scopes() {
        run_spring="true"
        run_spring_mybatis_plus="true"
        run_spring_jpa="true"
        run_quarkus="true"
        run_helidon="true"
        run_redisson="true"
    }

    if [[ "${event_name}" == "workflow_dispatch" ]]; then
        run_full="true"
        enable_all_scopes
    else
        local changed_path
        while IFS= read -r changed_path; do
            [[ -z "${changed_path}" ]] && continue
            case "${changed_path}" in
                README.md|README_ZH.md|CHANGELOG.md|AGENTS.md|docs/*|skills/*)
                    continue
                    ;;
            esac

            run_full="true"

            if [[ "${event_name}" != "pull_request" ]]; then
                enable_all_scopes
                break
            fi

            case "${changed_path}" in
                jfoundry-runtime/jfoundry-spring/*redisson*)
                    run_redisson="true"
                    ;;
                jfoundry-runtime/jfoundry-spring/*mybatis-plus*)
                    run_spring="true"
                    run_spring_mybatis_plus="true"
                    ;;
                jfoundry-runtime/jfoundry-spring/*jpa*)
                    run_spring="true"
                    run_spring_jpa="true"
                    ;;
                jfoundry-runtime/jfoundry-spring/*)
                    run_spring="true"
                    run_spring_mybatis_plus="true"
                    run_spring_jpa="true"
                    run_redisson="true"
                    ;;
                jfoundry-runtime/jfoundry-quarkus/*redisson*)
                    run_redisson="true"
                    ;;
                jfoundry-runtime/jfoundry-quarkus/pom.xml|jfoundry-runtime/jfoundry-quarkus/jfoundry-quarkus-integration-tests/*)
                    run_quarkus="true"
                    run_redisson="true"
                    ;;
                jfoundry-runtime/jfoundry-quarkus/*)
                    run_quarkus="true"
                    ;;
                jfoundry-runtime/jfoundry-helidon/*redisson*)
                    run_redisson="true"
                    ;;
                jfoundry-runtime/jfoundry-helidon/pom.xml|jfoundry-runtime/jfoundry-helidon/jfoundry-helidon-integration-tests/*)
                    run_helidon="true"
                    run_redisson="true"
                    ;;
                jfoundry-runtime/jfoundry-helidon/*)
                    run_helidon="true"
                    ;;
                jfoundry-runtime/jfoundry-jakarta/*)
                    run_quarkus="true"
                    run_helidon="true"
                    run_redisson="true"
                    ;;
                jfoundry-core/jfoundry-application/jfoundry-lock-core/*|jfoundry-integrations/jfoundry-lock-redisson/*)
                    run_redisson="true"
                    ;;
                jfoundry-integrations/jfoundry-persistence-mybatis-plus/*)
                    run_spring="true"
                    run_spring_mybatis_plus="true"
                    ;;
                jfoundry-integrations/jfoundry-persistence-jpa/*)
                    run_spring="true"
                    run_spring_jpa="true"
                    run_quarkus="true"
                    run_helidon="true"
                    ;;
                jfoundry-integrations/jfoundry-observability-otel/*)
                    run_spring="true"
                    run_quarkus="true"
                    run_helidon="true"
                    ;;
                jfoundry-core/jfoundry-domain/jfoundry-workflow-core/*|\
                jfoundry-core/jfoundry-application/jfoundry-workflow-engine/*|\
                jfoundry-core/jfoundry-infrastructure/jfoundry-workflow-jdbc/*|\
                jfoundry-core/jfoundry-application/jfoundry-outbox-core/*|\
                jfoundry-core/jfoundry-infrastructure/jfoundry-outbox-jdbc/*|\
                jfoundry-core/jfoundry-application/jfoundry-inbox-core/*|\
                jfoundry-core/jfoundry-infrastructure/jfoundry-inbox-jdbc/*|\
                jfoundry-core/jfoundry-infrastructure/jfoundry-idempotency-jdbc/*|\
                jfoundry-core/jfoundry-application/jfoundry-messaging-core/*|\
                jfoundry-core/jfoundry-application/jfoundry-domain-event-outbox-core/*|\
                jfoundry-integrations/jfoundry-messaging-jackson/*|\
                jfoundry-integrations/jfoundry-schema-migrator-jdbc/*)
                    run_spring="true"
                    run_spring_mybatis_plus="true"
                    run_spring_jpa="true"
                    run_quarkus="true"
                    run_helidon="true"
                    ;;
                *)
                    enable_all_scopes
                    break
                    ;;
            esac
        done
    fi

    printf 'run_full=%s\n' "${run_full}"
    printf 'run_spring=%s\n' "${run_spring}"
    printf 'run_spring_mybatis_plus=%s\n' "${run_spring_mybatis_plus}"
    printf 'run_spring_jpa=%s\n' "${run_spring_jpa}"
    printf 'run_quarkus=%s\n' "${run_quarkus}"
    printf 'run_helidon=%s\n' "${run_helidon}"
    printf 'run_redisson=%s\n' "${run_redisson}"
}

if [[ "${BASH_SOURCE[0]}" == "$0" ]]; then
    classify_ci_changes "$@"
fi
