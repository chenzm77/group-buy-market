import json
import time
from functools import lru_cache
from urllib.parse import urlencode

from lab import APPS, FULL, GROUP, HTTP, NS, ROOT, B, D, dc, port, redis, sql, wait


@lru_cache()
def url():
    return port("nacos", 8848) + "/nacos/v1/"


def nacos(api, **kw):
    with HTTP.open(url() + api, urlencode(kw).encode() if kw else None, timeout=5) as r:
        return r.read().decode()


def publish(name, content):
    if (
        nacos(
            "cs/configs", dataId=name, content=content, group=GROUP, tenant=NS, type=name.split(".")[-1]
        )
        != "true"
    ):
        raise ValueError(name)


def fetch(name):
    return nacos("cs/configs?" + urlencode(dict(dataId=name, group=GROUP, tenant=NS)))


def payment_config():
    def content(name):
        return "".join(
            line for line in (D / name).read_text().splitlines() if not line.startswith("---")
        )

    return f"""alipay:
  sandbox:
    app-id: "100000"
    gateway-url: http://channel:9010/pay
    seller-id: "100000"
    app-private-key: "{content("merchant.pem")}"
    alipay-public-key: "{content("channel.pub")}"
"""


def configs():
    wait("nacos", lambda: nacos("console/namespaces"))
    if NS not in nacos("console/namespaces"):
        assert nacos("console/namespaces", customNamespaceId=NS, namespaceName=NS) == "true"
    folder = ROOT / "deploy/nacos/configs"
    for p in folder.glob("*/*"):
        if p.suffix not in (".yaml", ".json"):
            continue
        prefix = p.stem.removeprefix("group-buy-market-")
        if p.parent.name == "extensions" and prefix not in (
            "order-creation",
            "auth-aliyun",
            "goods-sentinel-degrade",
            "order-sentinel-flow",
            "search-elasticsearch",
            "media-oss",
            "payment-alipay",
        ):
            continue
        if prefix in ("search-elasticsearch", "media-oss", "payment-alipay") and not FULL:
            continue
        if p.parent.name == "services" and prefix not in APPS + ["gateway"]:
            continue
        text = p.read_text().replace("useSSL=false", "useSSL=false&allowPublicKeyRetrieval=true")
        text = text.replace(
            "?useUnicode=true", "?useSSL=false&allowPublicKeyRetrieval=true&useUnicode=true"
        )
        if prefix == "payment-alipay":
            text = payment_config()
        if prefix == "media-oss":
            text = "aliyun:\n  oss:\n    endpoint: http://127.0.0.1:1\n    region: cn-beijing\n    access-key-id: disabled\n    access-key-secret: disabled\n    public-bucket-name: lab-public\n    private-bucket-name: lab-private\n    public-base-url: http://127.0.0.1:1\n"
        if prefix == "auth-aliyun":
            text = "aliyun:\n  pnvs:\n    access-key-id: disabled\n    access-key-secret: disabled\n    endpoint: localhost\n"
        if prefix == "order-creation":
            text = "order:\n  creation:\n    lease-seconds: 6\n    decision-timeout-seconds: 25\n"
        if prefix == "gateway-traffic":
            text = json.dumps(
                dict(
                    schemaVersion=2,
                    services={"group-buy-market-" + a: dict(defaultVersion="1.0.0") for a in APPS},
                )
            )
        publish(p.name, text)


def seed():
    configs()
    password = (D / "key").read_text()
    statements = [f"CREATE USER 'bench'@'%' IDENTIFIED BY '{password}';"]
    for a in APPS:
        if a in ("auth", "search"):
            continue
        db = "group_buy_market_" + a
        ddl = next((ROOT / ("group-buy-market-" + a) / "docs/sql/v1.0").glob("V100*")).read_text()
        statements.extend([f"CREATE DATABASE {db}; GRANT ALL ON {db}.* TO 'bench'@'%'; USE {db};", ddl])
    statements += [
        "USE group_buy_market_goods;",
        (B / "seed.sql").read_text(),
        (B / "system/seed.sql").read_text(),
    ]
    sql("\n".join(statements))
    print(
        redis(
            "EVAL",
            """for i=1,30000 do local sid='lab'..i
      redis.call('SET','session:'..sid,cjson.encode({sessionId=sid,userId=i,role='USER'}),'EX',43200)
    end return 30000""",
            "0",
        )
    )
    print(sql("select count(*) from group_buy_market_goods.spu"))
    if FULL:
        seed_es()


def seed_es():
    def es(path, method="GET", body=None):
        return json.loads(
            dc(
                "exec",
                "-T",
                "es",
                "curl",
                "-sf",
                "-X",
                method,
                "-H",
                "Content-Type: application/json",
                "http://localhost:9200/" + path,
                *(["--data-binary", "@-"] if body else []),
                stdin=body,
            )
        )

    wait("ES", lambda: es("_cluster/health")["status"] in ("yellow", "green"))
    es(
        "_index_template/spu",
        "PUT",
        (ROOT / "deploy/elasticsearch/templates/spu-template.json").read_text(),
    )
    es("spu_index", "PUT", "{}")
    now = int(time.time())
    for start in range(1, 100001, 2500):
        docs = []
        for i in range(start, start + 2500):
            # 与 PricePeriod.fromSchedule 保持一致，普通价补齐活动前后所有时段。
            periods = [dict(startTime=0, endTime=2**63 - 1, price=9900)]
            if i <= 100:
                periods = [
                    dict(startTime=0, endTime=now - 601, price=9900),
                    dict(startTime=now - 600, endTime=now + 86400, activityId=i, price=8900),
                    dict(startTime=now + 86401, endTime=2**63 - 1, price=9900),
                ]
            docs.extend(
                [
                    json.dumps({"index": {"_id": str(i)}}),
                    json.dumps(
                        dict(
                            spuId=i,
                            spuName="运动鞋-" + str(i),
                            tags=["跑步"],
                            mainImage="shoe.webp",
                            minPrice=9900,
                            pricePeriods=periods,
                            productVersion=0,
                            projectionVersion=0,
                            sales=0,
                            status=1,
                            createTime=1,
                        )
                    ),
                ]
            )
        if es("spu_index/_bulk?filter_path=errors", "POST", "\n".join(docs) + "\n")["errors"]:
            raise RuntimeError("index bulk failure")
    es("spu_index/_refresh", "POST")
    if es("spu_index/_count")["count"] != 100000:
        raise RuntimeError("index incomplete")


if __name__ == "__main__":
    seed()
