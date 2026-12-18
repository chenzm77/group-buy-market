source env.sh
export BENCH_DB=$(docker compose port db 3306)
export BENCH_REDIS=$(docker compose port cache 6379)
[[ "$BENCH_DB" == 127.0.0.1:* && "$BENCH_REDIS" == 127.0.0.1:* ]] || exit 1
export INVENTORY_TEST_JDBC_URL="jdbc:mysql://$BENCH_DB/bench?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC"
export INVENTORY_TEST_DB_USER=bench INVENTORY_TEST_DB_PASSWORD="$BENCH_PASSWORD" GOODS_TEST_REDIS_URL=redis://$BENCH_REDIS
