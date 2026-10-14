FROM alpine:3.22

RUN apk add --no-cache ca-certificates curl jq

WORKDIR /opt/es-init
COPY init-elasticsearch.sh ./
COPY templates/ ./templates/
COPY policies/ ./policies/
COPY indices/ ./indices/

# 用 sh 执行，不依赖 Windows 工作区是否保留脚本的可执行权限。
ENTRYPOINT ["sh", "/opt/es-init/init-elasticsearch.sh"]
