"""Check phase two on an uninstrumented build, including both order Outbox messages."""

import re
import time
import uuid

from checks import OUT, O, branch, confirmed, expect, record
from client import order, ready
from lab import dc, sql

ready()
key = "original-" + uuid.uuid4().hex
code, d = order(1, key)
expect(code == 200, "original create")
oid = int(d["orderId"])


def outbox():
    return sql(
        f"SELECT topic,tag,status,retry_count FROM {O}mq_outbox WHERE JSON_UNQUOTE(JSON_EXTRACT(payload_json,'$.orderId'))='{oid}'"
    )


expected = {
    ("order-event-topic", "OrderCreationCommitted", "SENT"),
    ("order-command-topic", "CancelUnpaidOrder", "SENT"),
}
end = time.monotonic() + 90
while True:
    db = outbox()
    sent = {tuple(line.split()[:3]) for line in db.splitlines()}
    if expected <= sent and confirmed(key):
        break
    if time.monotonic() >= end:
        break
    time.sleep(1)
row = branch(key)
(OUT / "original-db.txt").write_text(db + "\n" + "\n".join(row[2:]) + "\n")
log = dc("logs", "order")
errors = sorted(set(re.findall(r"MQClientException: The specified topic[^\n]+", log)))
(OUT / "original-error.txt").write_text("\n".join(errors) + "\n")
record("original", http=code, state=row, invalid_topics=len(errors))
expect(not errors, "RocketMQ rejected a topic, see original-error.txt")
expect(expected <= sent, "Order Outbox messages not sent, see original-db.txt")
expect(confirmed(key), "TCC branches did not confirm")
