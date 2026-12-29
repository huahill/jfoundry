#!/usr/bin/env bash

set -euo pipefail

require_bool() {
    local name="$1"
    local value="$2"
    if [[ "${value}" != "true" && "${value}" != "false" ]]; then
        echo "${name} must be true or false, received: ${value}" >&2
        return 2
    fi
}

verify_merge_gate() {
    if [[ "$#" -ne 25 ]]; then
        echo "Expected run_full, pull-request flag, 6 scope flags, plus 17 job results, received $# arguments." >&2
        return 2
    fi

    local run_full="$1"
    local is_pull_request="$2"
    local run_spring="$3"
    local run_spring_mybatis_plus="$4"
    local run_spring_jpa="$5"
    local run_quarkus="$6"
    local run_helidon="$7"
    local run_redisson="$8"
    shift 8

    local -a job_names=(
        "Documentation checks"
        "Repository metadata checks"
        "Dependency Review"
        "Test"
        "Package artifacts"
        "Spring middleware integration"
        "Quarkus middleware integration"
        "Helidon middleware integration"
        "Helidon Redisson integration"
        "Spring Native Image"
        "Spring Native Image (MyBatis-Plus)"
        "Spring Native Image (JPA Outbox)"
        "Spring Native Image (Redisson)"
        "Quarkus Native Image"
        "Quarkus Native Image (Redisson)"
        "Helidon Native Image"
        "Maven 4 compatibility"
    )
    local -a job_results=("$@")

    require_bool "run_full" "${run_full}"
    require_bool "is_pull_request" "${is_pull_request}"
    require_bool "run_spring" "${run_spring}"
    require_bool "run_spring_mybatis_plus" "${run_spring_mybatis_plus}"
    require_bool "run_spring_jpa" "${run_spring_jpa}"
    require_bool "run_quarkus" "${run_quarkus}"
    require_bool "run_helidon" "${run_helidon}"
    require_bool "run_redisson" "${run_redisson}"

    if [[ "${job_results[0]}" != "success" ]]; then
        echo "Documentation checks must succeed, received: ${job_results[0]}" >&2
        return 1
    fi

    if [[ "${run_full}" == "false" ]]; then
        return 0
    fi

    if [[ "${job_results[1]}" != "success" ]]; then
        echo "Repository metadata checks must succeed for code changes, received: ${job_results[1]}" >&2
        return 1
    fi

    if [[ "${is_pull_request}" == "true" && "${job_results[2]}" != "success" ]]; then
        echo "Dependency Review must succeed for code-change pull requests, received: ${job_results[2]}" >&2
        return 1
    fi

    local -a required_flags=(
        "true"                        # 0 Documentation checks (already checked)
        "true"                        # 1 Repository metadata checks (already checked)
        "${is_pull_request}"          # 2 Dependency Review (already checked)
        "true"                        # 3 Test
        "true"                        # 4 Package artifacts
        "${run_spring}"               # 5 Spring middleware integration
        "${run_quarkus}"              # 6 Quarkus middleware integration
        "${run_helidon}"              # 7 Helidon middleware integration
        "${run_redisson}"             # 8 Helidon Redisson integration
        "${run_spring}"               # 9 Spring Native Image
        "${run_spring_mybatis_plus}"  # 10 Spring Native Image (MyBatis-Plus)
        "${run_spring_jpa}"           # 11 Spring Native Image (JPA Outbox)
        "${run_redisson}"             # 12 Spring Native Image (Redisson)
        "${run_quarkus}"              # 13 Quarkus Native Image
        "${run_redisson}"             # 14 Quarkus Native Image (Redisson)
        "${run_helidon}"              # 15 Helidon Native Image
        "true"                        # 16 Maven 4 compatibility
    )

    local index
    for index in {3..16}; do
        if [[ "${required_flags[index]}" == "true" ]]; then
            if [[ "${job_results[index]}" != "success" ]]; then
                echo "${job_names[index]} must succeed for this change scope, received: ${job_results[index]}" >&2
                return 1
            fi
        else
            if [[ "${job_results[index]}" != "skipped" && "${job_results[index]}" != "success" ]]; then
                echo "${job_names[index]} must be skipped or succeed when out of scope, received: ${job_results[index]}" >&2
                return 1
            fi
        fi
    done
}

if [[ "${BASH_SOURCE[0]}" == "$0" ]]; then
    verify_merge_gate "$@"
fi
