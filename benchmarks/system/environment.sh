#!/bin/bash
set -eu
cd "$(dirname "$0")/.."
date -u
git rev-parse HEAD
uname -sm
if [ "$(uname)" = Darwin ]; then sysctl -n machdep.cpu.brand_string hw.memsize hw.ncpu; fi
java -version 2>&1
go version
docker info --format 'Docker {{.ServerVersion}}, {{.NCPU}} CPUs, {{.MemTotal}} bytes'
docker compose version
python3 system/lab.py ps --format '{{.Service}} {{.Image}} {{.State}}'
PYTHONPATH=system python3 - <<'PY'
from lab import *
print(sql("select version(),@@transaction_isolation,@@innodb_flush_log_at_trx_commit,@@sync_binlog"))
print(sql("select (select count(*) from group_buy_market_goods.spu),(select count(*) from group_buy_market_goods.sku),(select count(*) from group_buy_market_user.t_user)"))
print(dc('exec','-T','cache','redis-server','--version'))
PY
