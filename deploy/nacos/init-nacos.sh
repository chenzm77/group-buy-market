#!/usr/bin/env bash

set -Eeuo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
CONFIG_DIR="${NACOS_CONFIG_DIR:-${SCRIPT_DIR}/configs}"
NACOS_SERVER_URL="${NACOS_SERVER_URL:-http://127.0.0.1:8848}"
NACOS_NAMESPACE="${NACOS_NAMESPACE:-group-buy-market-dev}"
NACOS_NAMESPACE_NAME="${NACOS_NAMESPACE_NAME:-${NACOS_NAMESPACE}}"
NACOS_GROUP="${NACOS_GROUP:-GROUP_BUY_MARKET}"
NACOS_WAIT_ATTEMPTS="${NACOS_WAIT_ATTEMPTS:-60}"
NACOS_WAIT_INTERVAL_SECONDS="${NACOS_WAIT_INTERVAL_SECONDS:-2}"

NACOS_SERVER_URL="${NACOS_SERVER_URL%/}"
if [[ "${NACOS_SERVER_URL}" != */nacos ]]; then
    NACOS_BASE_URL="${NACOS_SERVER_URL}/nacos"
else
    NACOS_BASE_URL="${NACOS_SERVER_URL}"
fi

log() {
    printf '[nacos-init] %s\n' "$*"
}

fail() {
    printf '[nacos-init] ERROR: %s\n' "$*" >&2
    exit 1
}

require_command() {
    command -v "$1" >/dev/null 2>&1 || fail "required command not found: $1"
}

require_positive_integer() {
    [[ "$2" =~ ^[1-9][0-9]*$ ]] || fail "$1 must be a positive integer, actual: $2"
}

require_command curl
require_command jq
require_command find
require_command sort

require_positive_integer NACOS_WAIT_ATTEMPTS "${NACOS_WAIT_ATTEMPTS}"
require_positive_integer NACOS_WAIT_INTERVAL_SECONDS "${NACOS_WAIT_INTERVAL_SECONDS}"

[[ -d "${CONFIG_DIR}" ]] || fail "config directory does not exist: ${CONFIG_DIR}"

wait_for_nacos() {
    local attempt
    log "waiting for Nacos: ${NACOS_BASE_URL}"
    for ((attempt = 1; attempt <= NACOS_WAIT_ATTEMPTS; attempt++)); do
        if curl --silent --show-error --fail \
            "${NACOS_BASE_URL}/actuator/health" >/dev/null 2>&1; then
            log "Nacos is healthy"
            return 0
        fi
        sleep "${NACOS_WAIT_INTERVAL_SECONDS}"
    done
    fail "Nacos did not become healthy after ${NACOS_WAIT_ATTEMPTS} attempts"
}

ACCESS_TOKEN=""

login_if_required() {
    if [[ -z "${NACOS_USERNAME:-}" && -z "${NACOS_PASSWORD:-}" ]]; then
        log "Nacos credentials are not configured; continuing without authentication"
        return 0
    fi

    [[ -n "${NACOS_USERNAME:-}" ]] || fail "NACOS_USERNAME is required when NACOS_PASSWORD is set"
    [[ -n "${NACOS_PASSWORD:-}" ]] || fail "NACOS_PASSWORD is required when NACOS_USERNAME is set"

    local response
    response="$(curl --silent --show-error --fail \
        --request POST \
        --data-urlencode "username=${NACOS_USERNAME}" \
        --data-urlencode "password=${NACOS_PASSWORD}" \
        "${NACOS_BASE_URL}/v1/auth/login")" \
        || fail "failed to log in to Nacos"

    ACCESS_TOKEN="$(printf '%s' "${response}" | jq -r '.accessToken // empty')"
    [[ -n "${ACCESS_TOKEN}" ]] || fail "Nacos login response does not contain accessToken"
    log "authenticated with Nacos"
}

auth_query_args=()

prepare_auth_args() {
    if [[ -n "${ACCESS_TOKEN}" ]]; then
        auth_query_args=(--data-urlencode "accessToken=${ACCESS_TOKEN}")
    fi
}

ensure_namespace() {
    local response code
    if response="$(curl --silent --show-error --fail \
        --get \
        "${auth_query_args[@]}" \
        --data-urlencode "namespaceId=${NACOS_NAMESPACE}" \
        "${NACOS_BASE_URL}/v2/console/namespace" 2>/dev/null)"; then
        code="$(printf '%s' "${response}" | jq -r '.code // empty')"
        if [[ "${code}" == "0" ]]; then
            log "namespace already exists: ${NACOS_NAMESPACE}"
            return 0
        fi
    fi

    response="$(curl --silent --show-error --fail \
        --request POST \
        "${auth_query_args[@]}" \
        --data-urlencode "namespaceId=${NACOS_NAMESPACE}" \
        --data-urlencode "namespaceName=${NACOS_NAMESPACE_NAME}" \
        --data-urlencode "namespaceDesc=group-buy-market development environment" \
        "${NACOS_BASE_URL}/v2/console/namespace")" \
        || fail "failed to create namespace: ${NACOS_NAMESPACE}"

    code="$(printf '%s' "${response}" | jq -r '.code // empty')"
    [[ "${code}" == "0" && "$(printf '%s' "${response}" | jq -r '.data // false')" == "true" ]] \
        || fail "Nacos rejected namespace creation: ${response}"
    log "created namespace: ${NACOS_NAMESPACE}"
}

config_exists() {
    local data_id="$1"
    local response code
    response="$(curl --silent --show-error --fail \
        --get \
        "${auth_query_args[@]}" \
        --data-urlencode "namespaceId=${NACOS_NAMESPACE}" \
        --data-urlencode "group=${NACOS_GROUP}" \
        --data-urlencode "dataId=${data_id}" \
        "${NACOS_BASE_URL}/v2/cs/config" 2>/dev/null)" || return 1

    code="$(printf '%s' "${response}" | jq -r '.code // empty')"
    [[ "${code}" == "0" ]]
}

publish_config() {
    local file="$1"
    local data_id="$2"
    local relative_path response code success config_type
    relative_path="${file#${CONFIG_DIR}/}"
    case "${file}" in
        *.json) config_type=json ;;
        *.yaml|*.yml) config_type=yaml ;;
        *) fail "unsupported config format: ${file}" ;;
    esac

    response="$(curl --silent --show-error --fail \
        --request POST \
        "${auth_query_args[@]}" \
        --data-urlencode "namespaceId=${NACOS_NAMESPACE}" \
        --data-urlencode "group=${NACOS_GROUP}" \
        --data-urlencode "dataId=${data_id}" \
        --data-urlencode "type=${config_type}" \
        --data-urlencode "appName=group-buy-market" \
        --data-urlencode "desc=Initial config from deploy/nacos/configs/${relative_path}" \
        --data-urlencode "content@${file}" \
        "${NACOS_BASE_URL}/v2/cs/config")" \
        || fail "failed to publish config: ${data_id}"

    code="$(printf '%s' "${response}" | jq -r '.code // empty')"
    success="$(printf '%s' "${response}" | jq -r '.data // false')"
    [[ "${code}" == "0" && "${success}" == "true" ]] \
        || fail "Nacos rejected config ${data_id}: ${response}"
    log "published: ${data_id}"
}

import_configs() {
    local file data_id
    local total=0 published=0 skipped=0
    local -A seen_data_ids=()
    local -a config_files=()

    mapfile -t config_files < <(find "${CONFIG_DIR}" -type f \( -name '*.yaml' -o -name '*.yml' -o -name '*.json' \) | sort)
    [[ "${#config_files[@]}" -gt 0 ]] || fail "no .yaml, .yml or .json files found under ${CONFIG_DIR}"

    for file in "${config_files[@]}"; do
        data_id="$(basename "${file}")"
        if [[ "${file}" == *.json ]]; then
            jq empty "${file}" || fail "invalid JSON config: ${data_id}"
        fi
        if [[ -n "${seen_data_ids[${data_id}]:-}" ]]; then
            fail "duplicate DataId ${data_id}: ${seen_data_ids[${data_id}]} and ${file}"
        fi
        seen_data_ids["${data_id}"]="${file}"
    done

    for file in "${config_files[@]}"; do
        [[ -n "${file}" ]] || continue
        total=$((total + 1))
        data_id="$(basename "${file}")"

        if config_exists "${data_id}"; then
            skipped=$((skipped + 1))
            log "skipped existing config: ${data_id}"
        else
            publish_config "${file}" "${data_id}"
            published=$((published + 1))
        fi
    done

    log "completed: total=${total}, published=${published}, skipped=${skipped}"
}

wait_for_nacos
login_if_required
prepare_auth_args
ensure_namespace
import_configs

