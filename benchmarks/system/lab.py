"""Dedicated Compose project. No port on another host and no connection to the user's databases."""

import json
import os
import re
import secrets
import subprocess
import sys
import time
from pathlib import Path
from urllib.request import ProxyHandler, build_opener

B = Path(__file__).resolve().parents[1]
ROOT = B.parent
D = B / ".work/full"
D.mkdir(parents=True, exist_ok=True)
FILE = D / "compose.json"
CORE = "inventory marketing groupbuy user goods order auth".split()
MORE = "payment fulfillment refund media search".split()
FULL = os.environ.get("PROFILE") == "all"
APPS = CORE + MORE if FULL else CORE
NS = "group-buy-market-dev"
GROUP = "GROUP_BUY_MARKET"
HTTP = build_opener(ProxyHandler({}))


def dc(*args, stdin=None, timeout=180, check=True):
    p = subprocess.run(
        [
            "docker",
            "compose",
            "--project-name",
            "gbmtest" + (D / "key").read_text()[:10],
            "-f",
            str(FILE),
            *args,
        ],
        input=stdin,
        text=True,
        stdout=subprocess.PIPE,
        timeout=timeout,
        check=check,
    )
    return p.stdout.strip()


def port(s, n):
    a = dc("port", s, str(n))
    if not re.fullmatch("127.0.0.1:[0-9]+", a):
        raise ValueError(a)
    return "http://" + a


def sql(stmt):
    return dc(
        "exec",
        "-T",
        "db",
        "sh",
        "-c",
        'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -h127.0.0.1 -NBr -uroot --default-character-set=utf8mb4',
        stdin=stmt + ";\n",
    )


def redis(*args):
    return dc("exec", "-T", "cache", "redis-cli", *args)


def wait(label, fn, sec=150):
    limit = time.monotonic() + sec
    cause = None
    while time.monotonic() < limit:
        try:
            result = fn()
            if result:
                return result
        except Exception as e:
            cause = e
        time.sleep(1)
    raise RuntimeError(f"{label} did not become ready: {cause}")


def configure():
    key = D / "key"
    if not key.exists():
        key.touch(mode=0o600)
        key.write_text(secrets.token_hex(16))
    password = key.read_text()
    services = {}

    def service(name, image, env=None, cmd=None, vol=None, expose=None):
        s = {
            "image": image,
            "environment": env or {},
            "logging": {"driver": "json-file", "options": {"max-size": "12m", "max-file": "2"}},
        }
        if cmd:
            s["command"] = cmd
        if vol:
            s["volumes"] = [str(k) + ":" + v + ":ro" for k, v in vol.items()]
        if expose:
            s["ports"] = ["127.0.0.1::" + str(expose)]
        services[name] = s

    service(
        "db",
        "mysql:8.4",
        {"MYSQL_ROOT_PASSWORD": password},
        ["--innodb-buffer-pool-size=192M", "--max-connections=180", "--performance-schema=OFF"],
    )
    service("cache", "redis:7.4-alpine", cmd=["redis-server", "--save", "", "--appendonly", "no"])
    service(
        "nacos",
        "nacos/nacos-server:v2.5.1",
        dict(
            MODE="standalone",
            NACOS_AUTH_ENABLE="false",
            JVM_XMS="128m",
            JVM_XMX="256m",
            JVM_XMN="64m",
            JAVA_TOOL_OPTIONS="-XX:ActiveProcessorCount=2",
        ),
        expose=8848,
    )
    mq = "apache/rocketmq:5.3.2"
    service(
        "namesrv",
        mq,
        {"JAVA_OPT_EXT": "-Xms96m -Xmx96m -Xmn32m -XX:ActiveProcessorCount=2"},
        ["sh", "mqnamesrv"],
    )
    service(
        "broker",
        mq,
        {
            "NAMESRV_ADDR": "namesrv:9876",
            "JAVA_OPT_EXT": "-Xms192m -Xmx256m -Xmn96m -XX:ActiveProcessorCount=2",
        },
        ["sh", "mqbroker", "-c", "/tmp/lab.conf"],
        {B / "system/broker.conf": "/tmp/lab.conf"},
    )
    base = dict(
        NACOS_SERVER_ADDR="nacos:8848", NACOS_NAMESPACE=NS, NACOS_GROUP=GROUP, REDIS_HOST="cache"
    )
    if FULL:
        service(
            "channel",
            "redis:7.4-alpine",
            cmd=["/lab/channel"],
            vol={D / "channel": "/lab/channel", D / "channel.pem": "/lab/key.pem"},
        )
        service(
            "es",
            "elasticsearch:8.11.4",
            {
                "discovery.type": "single-node",
                "xpack.security.enabled": "false",
                "ES_JAVA_OPTS": "-Xms256m -Xmx256m -XX:ActiveProcessorCount=2",
                "ingest.geoip.downloader.enabled": "false",
                "xpack.ml.enabled": "false",
            },
        )
    for app in APPS + ["order2"]:
        name = app.rstrip("2")
        path = (
            D
            / ("more" if name in MORE else "src")
            / ("group-buy-market-" + name)
            / ("group-buy-market-" + name + "-trigger")
            / "target"
        )
        jar = next(path.glob("*.jar"), path / "app.jar")
        env = dict(
            base,
            MYSQL_HOST="db",
            MYSQL_USERNAME="bench",
            MYSQL_PASSWORD=password,
            ROCKETMQ_NAME_SERVER="namesrv:9876",
            NACOS_ADDRESS="nacos://nacos:8848?namespace=" + NS,
            JAVA_TOOL_OPTIONS="-Xms96m -Xmx256m -Xss512k -XX:ActiveProcessorCount=2 -XX:+UseSerialGC -Duser.timezone=Asia/Shanghai -Drocketmq.client.logLevel=WARN",
            SENTINEL_ENABLED="false",
            SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE="12",
            SPRING_DATASOURCE_HIKARI_MINIMUM_IDLE="1",
            DUBBO_APPLICATION_QOS_ENABLE="false",
            DUBBO_PROTOCOL_THREADS="48",
            DUBBO_CONSUMER_TIMEOUT="4000",
            DUBBO_CONSUMER_RETRIES="0",
            LOGGING_CONFIG="file:/lab/logback.xml",
        )
        if name == "goods" and os.environ.get("DETAIL_NATIVE") == "1":
            env.pop("DUBBO_PROTOCOL_THREADS")
            env["DUBBO_PROTOCOL_THREADPOOL"] = "virtual"
            if os.environ.get("DETAIL_HIGH") == "1":
                env["JAVA_TOOL_OPTIONS"] += " -Djdk.tracePinnedThreads=full"
        if FULL:
            env["JAVA_TOOL_OPTIONS"] = env["JAVA_TOOL_OPTIONS"].replace(
                "-Xms96m -Xmx256m",
                "-Xms48m -Xmx180m -XX:TieredStopAtLevel=1 -XX:ReservedCodeCacheSize=48m",
            )
        if name == "search":
            env["ELASTICSEARCH_HOST"] = "es"
        service(
            app,
            "eclipse-temurin:21-jre",
            env,
            ["java", "-jar", "/lab/app.jar"],
            {jar: "/lab/app.jar", B / "system/logback.xml": "/lab/logback.xml"},
        )
    service(
        "gateway",
        "redis:7.4-alpine",
        dict(
            base,
            OTEL_TRACES_SAMPLER_ARG="0",
            GATEWAY_RPC_TIMEOUT="8s",
            LOG_LEVEL="WARN",
            GOMAXPROCS="3",
        ),
        ["/lab/gateway", "-config", "/lab/bootstrap.yaml", "-observability", "/lab/otel.yaml"],
        {
            D / "gateway": "/lab/gateway",
            ROOT / "group-buy-market-gateway/configs/bootstrap.yaml": "/lab/bootstrap.yaml",
            ROOT / "deploy/observability/otel/gateway.yaml": "/lab/otel.yaml",
        },
        8080,
    )
    FILE.touch(mode=0o600)
    FILE.write_text(json.dumps(dict(services=services, networks={"default": {"internal": False}})))


def infra():
    if FILE.exists() and dc("ps", "-aq"):
        raise RuntimeError("Stack already exists. Use status or down.")
    configure()
    if dc("ps", "-aq"):
        raise RuntimeError("Stack already exists. Use status or reset.")
    dc("up", "-d", "db", "cache", "namesrv", "broker", "nacos", *(["es"] if FULL else []))
    wait("mysql", lambda: sql("select 1") == "1")
    print(port("nacos", 8848))


if __name__ == "__main__":
    if sys.argv[1] == "infra":
        infra()
    else:
        print(dc(*sys.argv[1:]))
