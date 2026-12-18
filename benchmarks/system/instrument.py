"""Disposable source overlay. No edits in the production checkout."""

from lab import B, D

src = D / "src"
if src.resolve() != B / ".work/full/src":
    raise ValueError("unexpected build directory")


def edit(app, name, edits):
    (path,) = (src / ("group-buy-market-" + app)).glob("*/src/main/java/**/" + name + ".java")
    data = path.read_text()
    for anchor, new in edits:
        if data.count(anchor) != 1:
            raise RuntimeError(f"changed source: {anchor}")
        data = data.replace(anchor, new)
    path.write_text(data)


serial = 'boolean benchSerial = new java.io.File("/tmp/bench-serial").exists();\n        '
edit(
    "goods",
    "GoodsApplicationService",
    [
        (
            "CompletableFuture<GroupBuyShopDetail> groupBuyFuture =",
            serial + "CompletableFuture<GroupBuyShopDetail> groupBuyFuture =",
        ),
        (
            "CompletableFuture<List<SaleableInventoryVO>> inventoryFuture =",
            "if (benchSerial) groupBuyFuture.join();\n        CompletableFuture<List<SaleableInventoryVO>> inventoryFuture =",
        ),
        (
            "CompletableFuture<List<AvailableCouponInfo>> couponFuture =",
            "if (benchSerial) inventoryFuture.join();\n        CompletableFuture<List<AvailableCouponInfo>> couponFuture =",
        ),
        (
            "ProductSalesStats salesStats = salesDomainService.findStatsBySpuId(spuId);",
            "if (benchSerial) couponFuture.join();\n        ProductSalesStats salesStats = salesDomainService.findStatsBySpuId(spuId);",
        ),
    ],
)
edit(
    "goods",
    "GoodsServiceRpc",
    [
        (
            "return CompletableFuture.supplyAsync(Context.current()",
            """if (new java.io.File("/tmp/bench-blocking").exists()) {
            return CompletableFuture.completedFuture(goodsApplicationService.queryProductDetailAsync(userId, request).join());
        }
        return CompletableFuture.supplyAsync(Context.current()""",
        )
    ],
)
edit(
    "order",
    "OrderCreationTccProcess",
    [
        ("var inventoryFuture = captureTry", serial + "    var inventoryFuture = captureTry"),
        (
            "var couponFuture = captureTry",
            "if (benchSerial) inventoryFuture.join();\n            var couponFuture = captureTry",
        ),
        (
            "var groupFuture = captureTry",
            "if (benchSerial) couponFuture.join();\n            var groupFuture = captureTry",
        ),
        (
            "txSupport.commitOrder(orderId,",
            """if (normalized.getRequestId().startsWith("fault-")) {
                java.io.File flag = new java.io.File("/tmp/bench-hold");
                long stop = System.nanoTime() + 45_000_000_000L;
                while (flag.exists() && System.nanoTime() < stop)
                    java.util.concurrent.locks.LockSupport.parkNanos(30_000_000L);
            }
            txSupport.commitOrder(orderId,""",
        ),
    ],
)
