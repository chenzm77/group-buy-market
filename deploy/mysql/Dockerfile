# 这是只运行 mysql 客户端的初始化任务，不是第二个 MySQL Server。
ARG MYSQL_IMAGE=mysql:8.4
FROM ${MYSQL_IMAGE}

WORKDIR /workspace
COPY deploy/mysql/init-mysql.sh /workspace/deploy/mysql/init-mysql.sh
COPY group-buy-market-user/docs/sql/ /workspace/group-buy-market-user/docs/sql/
COPY group-buy-market-goods/docs/sql/ /workspace/group-buy-market-goods/docs/sql/
COPY group-buy-market-inventory/docs/sql/ /workspace/group-buy-market-inventory/docs/sql/
COPY group-buy-market-groupbuy/docs/sql/ /workspace/group-buy-market-groupbuy/docs/sql/
COPY group-buy-market-marketing/docs/sql/ /workspace/group-buy-market-marketing/docs/sql/
COPY group-buy-market-order/docs/sql/ /workspace/group-buy-market-order/docs/sql/
COPY group-buy-market-payment/docs/sql/ /workspace/group-buy-market-payment/docs/sql/
COPY group-buy-market-fulfillment/docs/sql/ /workspace/group-buy-market-fulfillment/docs/sql/
COPY group-buy-market-refund/docs/sql/ /workspace/group-buy-market-refund/docs/sql/
COPY group-buy-market-media/docs/sql/ /workspace/group-buy-market-media/docs/sql/

ENTRYPOINT ["bash", "/workspace/deploy/mysql/init-mysql.sh"]
