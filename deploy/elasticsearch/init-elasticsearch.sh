#!/bin/sh

set -eu

SCRIPT_DIR="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
ES_URL="${ES_URL:-http://127.0.0.1:9200}"
ES_URL="${ES_URL%/}"
ES_WAIT_ATTEMPTS="${ES_WAIT_ATTEMPTS:-60}"
ES_WAIT_INTERVAL_SECONDS="${ES_WAIT_INTERVAL_SECONDS:-2}"
ES_CONNECT_TIMEOUT_SECONDS="${ES_CONNECT_TIMEOUT_SECONDS:-3}"
ES_REQUEST_TIMEOUT_SECONDS="${ES_REQUEST_TIMEOUT_SECONDS:-15}"

log() {
    printf '[es-init] %s\n' "$*"
}

fail() {
    printf '[es-init] ERROR: %s\n' "$*" >&2
    exit 1
}

require_positive_integer() {
    case "$2" in
        ''|*[!0-9]*|0|0*) fail "$1 must be a positive integer" ;;
    esac
}

for command_name in curl jq mktemp; do
    command -v "$command_name" >/dev/null 2>&1 || fail "required command not found: $command_name"
done
require_positive_integer ES_WAIT_ATTEMPTS "$ES_WAIT_ATTEMPTS"
require_positive_integer ES_WAIT_INTERVAL_SECONDS "$ES_WAIT_INTERVAL_SECONDS"
require_positive_integer ES_CONNECT_TIMEOUT_SECONDS "$ES_CONNECT_TIMEOUT_SECONDS"
require_positive_integer ES_REQUEST_TIMEOUT_SECONDS "$ES_REQUEST_TIMEOUT_SECONDS"

# ES 凭证只从环境变量读，不写入模板，也不打印到日志。
if [ -n "${ES_USERNAME:-}" ] || [ -n "${ES_PASSWORD:-}" ]; then
    [ -n "${ES_USERNAME:-}" ] && [ -n "${ES_PASSWORD:-}" ] \
        || fail "ES_USERNAME and ES_PASSWORD must be supplied together"
fi
if [ -n "${ES_CA_CERT:-}" ]; then
    [ -r "$ES_CA_CERT" ] || fail "ES_CA_CERT is not a readable file"
fi

# 先检查全部本地文件，避免传到一半才发现 JSON 写坏了。
for file in \
    "$SCRIPT_DIR/policies/application-log-retention.json" \
    "$SCRIPT_DIR/templates/spu-template.json" \
    "$SCRIPT_DIR/templates/application-log-template.json" \
    "$SCRIPT_DIR/indices/spu-index.json"; do
    jq -e 'type == "object"' "$file" >/dev/null || fail "invalid JSON object: $file"
done

RESPONSE_FILE="$(mktemp)"
trap 'rm -f "$RESPONSE_FILE"' EXIT
trap 'exit 1' HUP INT TERM

# HTTP 错误和连接失败分别判断，尤其不能把 401/403/500 当成“不存在”。
request() {
    method="$1"
    path="$2"
    body_file="${3:-}"
    set -- --silent --show-error \
        --connect-timeout "$ES_CONNECT_TIMEOUT_SECONDS" \
        --max-time "$ES_REQUEST_TIMEOUT_SECONDS" \
        --output "$RESPONSE_FILE" --write-out '%{http_code}' \
        --request "$method"
    if [ -n "${ES_USERNAME:-}" ]; then
        set -- "$@" --user "$ES_USERNAME:$ES_PASSWORD"
    fi
    if [ -n "${ES_CA_CERT:-}" ]; then
        set -- "$@" --cacert "$ES_CA_CERT"
    fi
    if [ -n "$body_file" ]; then
        set -- "$@" --header 'Content-Type: application/json' --data-binary "@$body_file"
    fi
    HTTP_STATUS="$(curl "$@" "$ES_URL$path")" || return 1
}

wait_for_es() {
    log "waiting for Elasticsearch"
    attempt=1
    while [ "$attempt" -le "$ES_WAIT_ATTEMPTS" ]; do
        # 单节点允许 yellow（其他已有索引可能配置了副本），但不能在 red 时初始化。
        request GET '/_cluster/health?wait_for_status=yellow&timeout=1s' || HTTP_STATUS=000
        case "$HTTP_STATUS" in
            401|403) fail "Elasticsearch rejected credentials or permissions (HTTP $HTTP_STATUS)" ;;
            200)
                if jq -e '.timed_out == false and (.status == "yellow" or .status == "green")' \
                    "$RESPONSE_FILE" >/dev/null; then
                    log "Elasticsearch is ready"
                    return
                fi
                ;;
        esac
        attempt=$((attempt + 1))
        if [ "$attempt" -le "$ES_WAIT_ATTEMPTS" ]; then
            sleep "$ES_WAIT_INTERVAL_SECONDS"
        fi
    done
    fail "Elasticsearch did not become ready after $ES_WAIT_ATTEMPTS attempts"
}

ensure_resource() {
    resource_path="$1"
    resource_file="$2"
    request GET "$resource_path" || fail "connection failed while checking $resource_path"
    case "$HTTP_STATUS" in
        200) log "skipped existing: $resource_path"; return ;;
        404) ;;
        *) fail "cannot check $resource_path (HTTP $HTTP_STATUS)" ;;
    esac

    request PUT "$resource_path" "$resource_file" || fail "connection failed while creating $resource_path; rerun to check the result"
    [ "$HTTP_STATUS" = 200 ] || fail "cannot create $resource_path (HTTP $HTTP_STATUS)"
    jq -e '.acknowledged == true' "$RESPONSE_FILE" >/dev/null \
        || fail "creation not acknowledged: $resource_path; rerun to check the result"
    log "created: $resource_path"
}

wait_for_es
ensure_resource '/_ilm/policy/gbm-app-logs-retention' "$SCRIPT_DIR/policies/application-log-retention.json"
ensure_resource '/_index_template/gbm-spu-template' "$SCRIPT_DIR/templates/spu-template.json"
ensure_resource '/_index_template/gbm-app-logs-template' "$SCRIPT_DIR/templates/application-log-template.json"
ensure_resource '/spu_index' "$SCRIPT_DIR/indices/spu-index.json"
log "completed; daily log indices will be created on first write"
