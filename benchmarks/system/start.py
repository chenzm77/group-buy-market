import json
import sys
import time

from client import ready
from lab import APPS, CORE, FULL, MORE, dc, infra, port, wait
from seed import fetch, seed


def start():
    if FULL:
        dc("up", "-d", "channel", *MORE)
        time.sleep(8)
    dc("up", "-d", *CORE)

    def manifests():
        ids = json.loads(fetch("group-buy-market-gateway-catalog.json"))["dataIds"]
        for a in APPS:
            if not any(x.startswith("group-buy-market-" + a + "-gateway-api-") for x in ids):
                return False
        return True

    wait("gateway manifests", manifests, 140)
    dc("up", "-d", "gateway")
    ready()
    print("Ready:", port("gateway", 8080), flush=True)


if __name__ == "__main__":
    if sys.argv[1] == "up":
        infra()
        seed()
    start()
