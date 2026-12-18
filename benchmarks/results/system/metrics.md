# 商城压测实测数据

吞吐按通过业务校验的请求计算，延迟包含失败响应，单位为毫秒。多轮展示各轮指标的中位数，样本数和成功数取总和。

## 核心服务与对照实验

|场景|方式|并发上限|轮数|成功 / 总数|成功 / 秒|P50|P95|P99|
|---|---|---:|---:|---:|---:|---:|---:|---:|
|goods|serial|16|3|23669 / 23669|2268.41|6.17|11.88|23.44|
|goods|blocking|16|3|26945 / 26945|2491.56|5.59|11.03|21.80|
|goods|current|16|3|30227 / 30227|2412.77|6.04|10.48|15.55|
|step|current|4|1|6055 / 6055|1513.06|2.43|4.00|5.50|
|step|current|48|1|9697 / 9697|2418.19|17.85|36.59|54.82|
|step|current|96|1|11027 / 11264|2741.99|31.72|58.95|76.91|
|step|current|8|1|6641 / 6641|1659.16|3.89|8.74|17.77|
|coupon|sequence|10|3|360 / 360|121.30|69.68|151.38|163.93|
|coupon|current|10|3|360 / 360|158.92|58.32|88.30|99.74|
|normal|current|10|3|360 / 360|254.39|36.61|50.21|53.40|
|group|current|10|3|360 / 360|216.94|42.99|67.05|74.23|
|peak|48|96|3|34155 / 34712|2263.49|36.34|73.29|197.35|
|peak|112|96|3|23449 / 23823|2031.26|38.13|88.36|179.10|

### 校验记录

保留每次运行及诊断重试的原始记录。字段含义见压测说明。

```jsonl
{"name": "audit-perf-", "groups": [["COMMITTED", "ORDER_CONFIRMED", "ORDER_CONFIRMED", "CONFIRMED", "1", "1", "792", "792", "0"], ["COMMITTED", "ORDER_CONFIRMED", "-", "-", "0", "0", "360", "360", "0"], ["COMMITTED", "ORDER_CONFIRMED", "-", "CONFIRMED", "0", "1", "360", "360", "0"]], "wrong": 0, "stock": 0, "quota": 0, "team": 0, "pending": 0}
{"name": "refresh", "http": {"401": 15, "200": 1}, "issued": 1}
{"name": "logout_old", "sessions_left": 0, "issued": 1, "http": {"401": 15, "200": 1}}
{"name": "logout_race", "sessions_left": 0, "issued": 0, "http": {"200": 1, "401": 15}}
{"name": "ban", "blocked": 200, "restored": 200}
{"name": "rush", "http": {"200/CREATED": 50, "409/1002": 250}, "available": 0, "locked": 50}
{"name": "duplicate", "responses": {"200/CREATED": 3}, "orders": 1, "branches": ["1814", "COMMITTED", "ORDER_CONFIRMED", "ORDER_CONFIRMED", "CONFIRMED"]}
{"name": "coupon", "responses": {"200/CREATED": 1, "409/7004": 1}}
{"name": "team", "responses": {"409/1002": 23, "200/CREATED": 1}, "locked": 2}
{"name": "audit-race-", "groups": [["COMMITTED", "ORDER_CONFIRMED", "ORDER_CONFIRMED", "CONFIRMED", "1", "1", "2", "2", "0"], ["ABORTED", "CREATION_CANCELLED", "CREATION_CANCELLED", "CANCELLED", "1", "1", "1", "0", "0"], ["ABORTED", "CREATION_CANCELLED", "-", "CANCELLED", "0", "1", "23", "0", "0"], ["COMMITTED", "ORDER_CONFIRMED", "-", "CONFIRMED", "0", "1", "2", "2", "0"], ["COMMITTED", "ORDER_CONFIRMED", "-", "-", "0", "0", "50", "50", "0"], ["ABORTED", "CREATION_CANCELLED", "-", "-", "0", "0", "250", "0", "0"]], "wrong": 0, "stock": 0, "quota": 0, "team": 0, "pending": 0}
{"name": "refresh", "http": {"401": 15, "200": 1}, "issued": 1}
{"name": "logout_old", "sessions_left": 0, "issued": 1, "http": {"401": 15, "200": 1}}
{"name": "logout_race", "sessions_left": 0, "issued": 0, "http": {"200": 1, "401": 15}}
{"name": "ban", "blocked": 403, "restored": 200, "anonymous": 200, "coupons": 0}
{"name": "broker_offline", "response": 200, "outbox": ["PENDING", "1"], "state": ["1844", "COMMITTED", "RESERVED", "RESERVED", "TRIED"]}
{"name": "broker_recovered", "outbox": ["SENT", "1"], "state": ["1844", "COMMITTED", "ORDER_CONFIRMED", "ORDER_CONFIRMED", "CONFIRMED"], "seconds": 7.115}
{"name": "before_crash", "keys": ["fault-2a3ebf62take", "fault-2a3ebf62orphan"], "states": [["1845", "TRYING", "RESERVED", "RESERVED", "TRIED"], ["1846", "TRYING", "RESERVED", "RESERVED", "TRIED"]], "deadline": 19}
{"name": "takeover", "initial": [502, 502], "attempts": [[200, "-"]], "seconds": 10.666, "state": ["1845", "COMMITTED", "ORDER_CONFIRMED", "ORDER_CONFIRMED", "CONFIRMED"], "same_order": true, "new_owner": true, "same_price": true}
{"name": "canary", "users": 500, "selected": 99, "wrong": 0}
{"name": "switch", "kept": true, "n": 4867, "ok": 4867, "seconds": 5.005, "success_s": 972.43, "p50": 4.9805, "p95": 11.2652, "p99": 28.2177, "maximum": 110.8917, "results": {"200/ok": 4867}}
{"name": "orphan", "state": ["1846", "ABORTED", "CREATION_CANCELLED", "CREATION_CANCELLED", "CANCELLED"], "seconds": 65.43}
{"name": "audit-fault-2a3ebf62", "groups": [["ABORTED", "CREATION_CANCELLED", "CREATION_CANCELLED", "CANCELLED", "1", "1", "1", "0", "0"], ["COMMITTED", "ORDER_CONFIRMED", "ORDER_CONFIRMED", "CONFIRMED", "1", "1", "1", "1", "0"]], "wrong": 0, "stock": 0, "quota": 0, "team": 0, "pending": 0}
```

## 全部服务与持续流量

|场景|方式|并发上限|轮数|成功 / 总数|成功 / 秒|P50|P95|P99|
|---|---|---:|---:|---:|---:|---:|---:|---:|
|search|current|8|3|8026 / 8026|691.74|10.87|17.59|23.91|
|mixed|all|24|1|12000 / 12000|99.98|5.84|20.33|67.54|
|mixed|detail|24|1|6000 / 6000|49.99|5.35|15.15|193.06|
|mixed|search|24|1|3000 / 3000|25.00|7.63|13.61|38.67|
|mixed|profile|24|1|1200 / 1200|10.00|3.67|7.10|17.54|
|mixed|readOrder|24|1|1200 / 1200|10.00|3.81|7.39|17.16|
|mixed|create|24|1|600 / 600|5.00|19.99|51.86|336.50|

混合流量包含排队时间。all 行与各接口行是同一批样本，时间窗口按计划发起时间划分。

|窗口 / 秒|成功 / 总数|P95|P99|最大值|
|---|---:|---:|---:|---:|
|0–10|1000 / 1000|55.32|372.31|972.38|
|10–20|1000 / 1000|39.27|334.06|404.11|
|20–30|1000 / 1000|24.01|230.60|394.64|
|30–40|1000 / 1000|17.10|23.83|59.73|
|40–50|1000 / 1000|18.43|26.94|48.06|
|50–60|1000 / 1000|21.61|42.73|129.31|
|60–70|1000 / 1000|18.25|36.06|77.92|
|70–80|1000 / 1000|17.43|23.40|45.46|
|80–90|1000 / 1000|17.71|42.63|130.27|
|90–100|1000 / 1000|15.43|19.26|31.61|
|100–110|1000 / 1000|16.72|26.95|59.99|
|110–120|1000 / 1000|18.75|34.78|88.83|

### 校验记录

保留每次运行及诊断重试的原始记录。字段含义见压测说明。

```jsonl
{"name": "presign", "status": 200, "headers": ["Content-Type", "x-oss-forbid-overwrite"]}
{"name": "audit-mix-", "groups": [["COMMITTED", "ORDER_CONFIRMED", "ORDER_CONFIRMED", "CONFIRMED", "1", "1", "600", "600", "0"]], "wrong": 0, "stock": 0, "quota": 0, "team": 0, "pending": 0}
{"name": "canary", "users": 500, "selected": 97, "wrong": 3}
{"name": "group_paid", "orders": [604, 605], "callbacks": 6, "team": 602}
{"name": "fulfillment", "denied": 403, "state": ["RECEIVED", "RECEIVED", "SOLD", "SUCCESS", "-"]}
{"name": "canary", "invalid": 0, "users": 500, "selected": 99, "wrong": 0}
{"name": "switch", "control": 20002, "kept": true, "n": 4876, "ok": 4876, "seconds": 5.0023, "success_s": 974.75, "p50": 5.5249, "p95": 10.116, "p99": 16.255, "maximum": 28.8515, "results": {"200/ok": 4876}}
{"name": "group_paid", "orders": [607, 608], "callbacks": 6, "team": 603}
{"name": "fulfillment", "denied": 403, "state": ["RECEIVED", "RECEIVED", "SOLD", "SUCCESS", "-"]}
{"name": "refund", "state": ["CLOSED", "CANCELED", "REFUNDED", "REFUNDED", "SUCCESS"]}
{"name": "order_cancel", "state": ["CANCELLED", "-", "RELEASED", "-", "-"]}
{"name": "expiry", "groups": [["CANCELLED", "RELEASED", "RELEASED", "CANCELED", "AVAILABLE", "600"]], "deadline": 1797597856.0, "observed": 1797597861.79202}
{"name": "ship_race", "ids": [613, 614, 611, 612, 616, 618, 615, 617, 620, 621, 619, 622], "codes": [409, 200, 200, 200, 200, 200, 200, 200, 200, 200, 200, 200, 200, 200, 200, 200, 200, 409, 200, 409, 200, 409, 200, 409], "states": {"612": ["SHIPPED", "SHIPPED", "SOLD", "SUCCESS", "CANCEL_REJECTED"], "613": ["SHIPPED", "SHIPPED", "SOLD", "SUCCESS", "-"], "611": ["SHIPPED", "SHIPPED", "SOLD", "SUCCESS", "CANCEL_REJECTED"], "614": ["SHIPPED", "SHIPPED", "SOLD", "SUCCESS", "CANCEL_REJECTED"], "617": ["SHIPPED", "SHIPPED", "SOLD", "SUCCESS", "CANCEL_REJECTED"], "615": ["SHIPPED", "SHIPPED", "SOLD", "SUCCESS", "CANCEL_REJECTED"], "616": ["SHIPPED", "SHIPPED", "SOLD", "SUCCESS", "CANCEL_REJECTED"], "618": ["SHIPPED", "SHIPPED", "SOLD", "SUCCESS", "CANCEL_REJECTED"], "622": ["CLOSED", "CANCELED", "REFUNDED", "REFUNDED", "SUCCESS"], "621": ["CLOSED", "CANCELED", "REFUNDED", "REFUNDED", "SUCCESS"], "620": ["CLOSED", "CANCELED", "REFUNDED", "REFUNDED", "SUCCESS"], "619": ["CLOSED", "CANCELED", "REFUNDED", "REFUNDED", "SUCCESS"]}, "unexpected": []}
```
