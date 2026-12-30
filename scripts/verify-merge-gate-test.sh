#!/usr/bin/env bash

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

source "${SCRIPT_DIR}/verify-merge-gate.sh"

readonly SUCCESS="success"
readonly SKIPPED="skipped"
readonly FAILURE="failure"
readonly ALL_SCOPES=("true" "true" "true" "true" "true" "true")
readonly NO_SCOPES=("false" "false" "false" "false" "false" "false")
readonly REQUIRED_FULL_RESULTS=(
    "${SUCCESS}" "${SUCCESS}" "${SUCCESS}" "${SUCCESS}" "${SUCCESS}" "${SUCCESS}"
    "${SUCCESS}" "${SUCCESS}" "${SUCCESS}" "${SUCCESS}" "${SUCCESS}"
    "${SUCCESS}" "${SUCCESS}" "${SUCCESS}"
)

assert_succeeds() {
    if ! verify_merge_gate "$@"; then
        echo "Expected merge gate to succeed." >&2
        exit 1
    fi
}

assert_fails() {
    if verify_merge_gate "$@" >/dev/null 2>&1; then
        echo "Expected merge gate to fail." >&2
        exit 1
    fi
}

docs_only_rest=(
    "${SKIPPED}" "${SKIPPED}"
    "${SKIPPED}" "${SKIPPED}" "${SKIPPED}" "${SKIPPED}" "${SKIPPED}" "${SKIPPED}" "${SKIPPED}"
    "${SKIPPED}" "${SKIPPED}" "${SKIPPED}" "${SKIPPED}" "${SKIPPED}" "${SKIPPED}" "${SKIPPED}"
)

assert_succeeds false false "${NO_SCOPES[@]}" "${SUCCESS}" "${docs_only_rest[@]}"
assert_fails false false "${NO_SCOPES[@]}" "${FAILURE}" "${docs_only_rest[@]}"
assert_succeeds false true "${NO_SCOPES[@]}" "${SUCCESS}" "${docs_only_rest[@]}"
assert_succeeds false true "${NO_SCOPES[@]}" "${SUCCESS}" "${SKIPPED}" "${FAILURE}" "${docs_only_rest[@]:2}"
assert_succeeds true true "${ALL_SCOPES[@]}" "${SUCCESS}" "${SUCCESS}" "${SUCCESS}" "${REQUIRED_FULL_RESULTS[@]}"
assert_succeeds true false "${ALL_SCOPES[@]}" "${SUCCESS}" "${SUCCESS}" "${SKIPPED}" "${REQUIRED_FULL_RESULTS[@]}"

# When all scopes are required, skipping any native job fails
full_results_with_skipped_native=("${REQUIRED_FULL_RESULTS[@]}")
full_results_with_skipped_native[8]="${SKIPPED}"
assert_fails true true "${ALL_SCOPES[@]}" "${SUCCESS}" "${SUCCESS}" "${SUCCESS}" "${full_results_with_skipped_native[@]}"

# When Redisson is out of scope, skipping the 3 Redisson jobs succeeds
workflow_scopes=("true" "true" "true" "true" "true" "false")
workflow_results=("${REQUIRED_FULL_RESULTS[@]}")
workflow_results[5]="${SKIPPED}"   # Helidon Redisson integration
workflow_results[9]="${SKIPPED}"   # Spring Native Image (Redisson)
workflow_results[11]="${SKIPPED}"  # Quarkus Native Image (Redisson)
assert_succeeds true true "${workflow_scopes[@]}" "${SUCCESS}" "${SUCCESS}" "${SUCCESS}" "${workflow_results[@]}"

# Even if out of scope, a failed job must still fail the merge gate
workflow_results_failed=("${workflow_results[@]}")
workflow_results_failed[5]="${FAILURE}"
assert_fails true true "${workflow_scopes[@]}" "${SUCCESS}" "${SUCCESS}" "${SUCCESS}" "${workflow_results_failed[@]}"

# When only Quarkus is in scope, skipping Spring/Helidon/Redisson succeeds, but skipping Quarkus fails
quarkus_only_scopes=("false" "false" "false" "true" "false" "false")
quarkus_only_results=(
    "${SUCCESS}" "${SUCCESS}"   # Test, Package
    "${SKIPPED}"                # Spring middleware
    "${SUCCESS}"                # Quarkus middleware
    "${SKIPPED}"                # Helidon middleware
    "${SKIPPED}"                # Helidon Redisson
    "${SKIPPED}"                # Spring Native
    "${SKIPPED}"                # Spring Native MyBatis-Plus
    "${SKIPPED}"                # Spring Native JPA
    "${SKIPPED}"                # Spring Native Redisson
    "${SUCCESS}"                # Quarkus Native
    "${SKIPPED}"                # Quarkus Native Redisson
    "${SKIPPED}"                # Helidon Native
    "${SUCCESS}"                # Maven 4
)
assert_succeeds true true "${quarkus_only_scopes[@]}" "${SUCCESS}" "${SUCCESS}" "${SUCCESS}" "${quarkus_only_results[@]}"

quarkus_skipped_native=("${quarkus_only_results[@]}")
quarkus_skipped_native[10]="${SKIPPED}"
assert_fails true true "${quarkus_only_scopes[@]}" "${SUCCESS}" "${SUCCESS}" "${SUCCESS}" "${quarkus_skipped_native[@]}"

full_results_with_failed_test=("${REQUIRED_FULL_RESULTS[@]}")
full_results_with_failed_test[0]="${FAILURE}"
assert_fails true true "${ALL_SCOPES[@]}" "${SUCCESS}" "${SUCCESS}" "${SUCCESS}" "${full_results_with_failed_test[@]}"

echo "Merge gate verification tests passed."
