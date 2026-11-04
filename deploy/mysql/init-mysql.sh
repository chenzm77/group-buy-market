#!/usr/bin/env bash

# 一次性部署任务：建各服务的逻辑库，再执行仓库里唯一一份原始 DDL/DML。
# 不启动 mysqld、不迁移旧库、不清表、不重置号段，也不负责后续 ALTER 升级。
set -Eeuo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "${SCRIPT_DIR}/../.." && pwd)"
MYSQL_HOST="${MYSQL_HOST:-127.0.0.1}"
MYSQL_PORT="${MYSQL_PORT:-3306}"
MYSQL_INIT_USERNAME="${MYSQL_INIT_USERNAME:-root}"
MYSQL_WAIT_ATTEMPTS="${MYSQL_WAIT_ATTEMPTS:-60}"
MYSQL_WAIT_INTERVAL_SECONDS="${MYSQL_WAIT_INTERVAL_SECONDS:-2}"

log() { printf '[mysql-init] %s\n' "$*"; }
fail() { printf '[mysql-init] ERROR: %s\n' "$*" >&2; exit 1; }

for command_name in mysql mktemp; do
    command -v "$command_name" >/dev/null 2>&1 || fail "required command not found: $command_name"
done
[[ "$MYSQL_PORT" =~ ^[1-9][0-9]{0,4}$ ]] && (( MYSQL_PORT <= 65535 )) || fail "invalid MYSQL_PORT"
[[ "$MYSQL_WAIT_ATTEMPTS" =~ ^[1-9][0-9]*$ ]] || fail "invalid MYSQL_WAIT_ATTEMPTS"
[[ "$MYSQL_WAIT_INTERVAL_SECONDS" =~ ^[1-9][0-9]*$ ]] || fail "invalid MYSQL_WAIT_INTERVAL_SECONDS"

services=()
databases=()
scripts=()
declare -A registered_databases=()

register_service() {
    local service="$1" database="$2" sql_file="${REPO_ROOT}/$3"
    # 库名会进入 CREATE DATABASE；只允许安全的简单标识符，也拒绝两个服务指向同一个库。
    [[ "$database" =~ ^[a-z][a-z0-9_]{0,63}$ ]] || fail "invalid database name for $service"
    [[ -z "${registered_databases[$database]+present}" ]] || fail "database reused by multiple services: $database"
    [[ -r "$sql_file" && -s "$sql_file" ]] || fail "SQL file unreadable or empty for $service"
    registered_databases[$database]="$service"
    services+=("$service")
    databases+=("$database")
    scripts+=("$sql_file")
}

# 与 Nacos 服务配置的 *_DB_NAME 占位符保持一致。Auth/Search 不使用 MySQL，不登记。
register_service user "${USER_DB_NAME-group_buy_market_user}" group-buy-market-user/docs/sql/v1.0/V100__user_schema.sql
register_service goods "${GOODS_DB_NAME-group_buy_market_goods}" group-buy-market-goods/docs/sql/v1.0/V100__goods_schema.sql
register_service inventory "${INVENTORY_DB_NAME-group_buy_market_inventory}" group-buy-market-inventory/docs/sql/v1.0/V100__inventory_schema.sql
register_service groupbuy "${GROUPBUY_DB_NAME-group_buy_market_groupbuy}" group-buy-market-groupbuy/docs/sql/v1.0/V100__groupbuy_schema.sql
register_service marketing "${MARKETING_DB_NAME-group_buy_market_marketing}" group-buy-market-marketing/docs/sql/v1.0/V100__marketing_schema.sql
register_service order "${ORDER_DB_NAME-group_buy_market_order}" group-buy-market-order/docs/sql/v1.0/V100__order_schema.sql
register_service payment "${PAYMENT_DB_NAME-group_buy_market_payment}" group-buy-market-payment/docs/sql/v1.0/V100__payment_schema.sql
register_service fulfillment "${FULFILLMENT_DB_NAME-group_buy_market_fulfillment}" group-buy-market-fulfillment/docs/sql/v1.0/V100__fulfillment_schema.sql
register_service refund "${REFUND_DB_NAME-group_buy_market_refund}" group-buy-market-refund/docs/sql/v1.0/V100__refund_schema.sql
register_service media "${MEDIA_DB_NAME-group_buy_market_media}" group-buy-market-media/docs/sql/v1.0/V100__media_asset.sql

# 使用 0600 临时客户端配置传递凭证，密码不放在命令行参数或日志中。
# 也可直接指定 Docker Secret 挂载的 mysql 客户端配置文件（包含 [client] 用户/密码/TLS 选项）。
AUTH_FILE="${MYSQL_INIT_DEFAULTS_FILE:-}"
OWN_AUTH_FILE=""
cleanup() { if [[ -n "$OWN_AUTH_FILE" ]]; then rm -f -- "$OWN_AUTH_FILE"; fi; }
trap cleanup EXIT
trap 'exit 1' HUP INT TERM

quote_option() {
    local value="$1"
    value="${value//\\/\\\\}"
    value="${value//\"/\\\"}"
    value="${value//$'\n'/\\n}"
    value="${value//$'\r'/\\r}"
    value="${value//$'\t'/\\t}"
    printf '"%s"' "$value"
}

if [[ -n "$AUTH_FILE" ]]; then
    [[ -r "$AUTH_FILE" ]] || fail "MYSQL_INIT_DEFAULTS_FILE is not readable"
else
    init_password="${MYSQL_INIT_PASSWORD:-${MYSQL_ROOT_PASSWORD:-${MYSQL_PASSWORD:-}}}"
    [[ -n "$init_password" ]] || fail "configure MYSQL_INIT_PASSWORD or MYSQL_INIT_DEFAULTS_FILE"
    umask 077
    OWN_AUTH_FILE="$(mktemp)"
    AUTH_FILE="$OWN_AUTH_FILE"
    {
        printf '[client]\nuser='
        quote_option "$MYSQL_INIT_USERNAME"
        printf '\npassword='
        quote_option "$init_password"
        printf '\n'
    } > "$AUTH_FILE"
    unset init_password
fi

mysql_command=(mysql "--defaults-extra-file=$AUTH_FILE" --protocol=TCP
    "--host=$MYSQL_HOST" "--port=$MYSQL_PORT" --connect-timeout=3
    --default-character-set=utf8mb4 --batch --skip-column-names)

log "waiting for MySQL"
ready=false
for (( attempt=1; attempt<=MYSQL_WAIT_ATTEMPTS; attempt++ )); do
    # mysqladmin ping 在拒绝认证时也可能返回成功；这里验证可认证并真正执行 SQL。
    if "${mysql_command[@]}" --execute='SELECT 1' >/dev/null 2>&1; then ready=true; break; fi
    if (( attempt < MYSQL_WAIT_ATTEMPTS )); then sleep "$MYSQL_WAIT_INTERVAL_SECONDS"; fi
done
[[ "$ready" == true ]] || fail "MySQL connection/authentication was not ready after $MYSQL_WAIT_ATTEMPTS attempts"

for index in "${!services[@]}"; do
    database="${databases[$index]}"
    log "initializing ${services[$index]}: $database"
    "${mysql_command[@]}" --execute="CREATE DATABASE IF NOT EXISTS \`$database\` CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;" \
        || fail "cannot create database for ${services[$index]}"
    # --database 明确选择目标库。保留原 SQL 的建表和 INSERT IGNORE，遇错立即停止，不用 --force。
    "${mysql_command[@]}" "--database=$database" < "${scripts[$index]}" \
        || fail "SQL initialization failed for ${services[$index]}; previous DDL may already be committed"
done
log "completed: ${#services[@]} service databases; no existing business data migrated or deleted"
