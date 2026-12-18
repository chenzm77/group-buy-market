#!/usr/bin/env bash
set -eu
cd "$(dirname "$0")"
source connect.sh
{
date -u
git rev-parse HEAD
uname -sm
sysctl -n machdep.cpu.brand_string hw.memsize hw.ncpu || true
java -version 2>&1
go version
docker info --format 'Docker {{.ServerVersion}}, {{.NCPU}} CPUs, {{.MemTotal}} bytes'
docker compose version
for s in db cache; do
    docker inspect --format '{{.Config.Image}} {{.Image}}' "$(docker compose ps -q "$s")"
done
docker compose exec -T db sh -c 'MYSQL_PWD="$MYSQL_PASSWORD" mysql -h127.0.0.1 -u bench bench -e "select version(),@@transaction_isolation,@@innodb_flush_log_at_trx_commit,@@sync_binlog; select (select count(*) from spu) as spus,(select count(*) from sku) as skus,(select count(*) from spu_spec_key) as spec_keys,(select count(*) from spu_spec_value) as spec_values;"'
docker compose exec -T cache redis-server --version
} > "$BENCH_RESULTS/environment.txt"
