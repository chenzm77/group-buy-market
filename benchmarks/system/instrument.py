"""Disposable source overlay. No edits in the production checkout."""

import os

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
detail_call = "return goodsApplicationService.queryProductDetailAsync(userId, request);"
edit(
    "goods",
    "GoodsServiceRpc",
    [
        (
            detail_call,
            """if (new java.io.File("/tmp/bench-blocking").exists()) {
                return CompletableFuture.completedFuture(goodsApplicationService.queryProductDetailAsync(userId, request).join());
            }
            """ + detail_call,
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

# Extra probes are opt-in. 29999 is the existing readiness user, excluded from load.
if os.environ.get("DETAIL_PROBE") == "1":
    signature = "public CompletableFuture<ProductDetailDTO> queryProductDetail(ProductDetailRequestDTO request) {"
    edit(
        "goods",
        "GoodsServiceRpc",
        [
            (
                signature,
                signature
                + """
        if (Long.valueOf(29999).equals(rpcUserContext.getUserId())) {
            // Only called with the driver quiescent. No I/O on measured requests.
            try {
                java.nio.file.Files.writeString(java.nio.file.Path.of("/tmp/bench-stats"),
                    calls.sum() + " " + heldNanos.sum() + " " + peak.getAndSet(0) + " " + active.get()
                    + " " + virtualCalls.sum() + " " + (Thread.currentThread().isVirtual() ? 1 : 0));
            } catch (java.io.IOException e) { throw new IllegalStateException(e); }
            return benchDetail(request);
        }
        if (Thread.currentThread().isVirtual()) virtualCalls.increment();
        peak.accumulateAndGet(active.incrementAndGet(), Math::max);
        long start = System.nanoTime();
        try {
            return benchDetail(request);
        } finally {
            heldNanos.add(System.nanoTime() - start);
            calls.increment();
            active.decrementAndGet();
        }
    }

    private static final java.util.concurrent.atomic.LongAdder virtualCalls = new java.util.concurrent.atomic.LongAdder();
    private static final java.util.concurrent.atomic.LongAdder calls = new java.util.concurrent.atomic.LongAdder();
    private static final java.util.concurrent.atomic.LongAdder heldNanos = new java.util.concurrent.atomic.LongAdder();
    private static final java.util.concurrent.atomic.AtomicInteger active = new java.util.concurrent.atomic.AtomicInteger();
    private static final java.util.concurrent.atomic.AtomicInteger peak = new java.util.concurrent.atomic.AtomicInteger();

    private CompletableFuture<ProductDetailDTO> benchDetail(ProductDetailRequestDTO request) {""",
            ),
            # Only the comparison variant reinstates the former manual handoff.
            (
                detail_call,
                """if (new java.io.File("/tmp/bench-manual").exists()) {
                var attachments = new java.util.HashMap<>(org.apache.dubbo.rpc.RpcContext.getServerAttachment().getObjectAttachments());
                var serviceContext = org.apache.dubbo.rpc.RpcContext.storeServiceContext();
                return CompletableFuture.supplyAsync(io.opentelemetry.context.Context.current().wrapSupplier(() -> {
                    org.apache.dubbo.rpc.RpcContext.restoreServiceContext(serviceContext);
                    org.apache.dubbo.rpc.RpcContext.getServerAttachment().setObjectAttachments(attachments);
                    try {
                        return goodsApplicationService.queryProductDetailAsync(userId, request);
                    } finally {
                        org.apache.dubbo.rpc.RpcContext.removeContext();
                    }
                }), Thread::startVirtualThread).thenCompose(java.util.function.Function.identity());
            }
            """ + detail_call,
            ),
        ],
    )
    for app, name, method in [
        (
            "inventory",
            "InventoryServiceRpc",
            "batchQuerySaleableInventory(List<Long> skuIds, Long activityId) {",
        ),
        ("marketing", "MarketingServiceRpc", "queryAvailableCoupons(Long userId, Long spuId) {"),
        ("groupbuy", "GroupBuyServiceRpc", "serveForShopDetail(ShopDetailGroupRequestDTO request) {"),
    ]:
        edit(
            app,
            name,
            [
                (
                    method,
                    method
                    + """
        if (new java.io.File("/tmp/bench-slow").exists())
            java.util.concurrent.locks.LockSupport.parkNanos(25_000_000L);""",
                )
            ],
        )

# Diagnostic run only. A platform thread can still capture virtual stacks if
# all virtual-thread carriers are occupied. Never run this on the timed path.
if os.environ.get("DETAIL_HIGH") == "1" and os.environ.get("DETAIL_PROBE") == "1":
    signature = "@Override\n    " + signature
    edit(
        "goods",
        "GoodsServiceRpc",
        [
            (
                signature,
                """static {
        Thread.ofPlatform().daemon().name("benchmark-dump").start(() -> {
            var signal = java.nio.file.Path.of("/tmp/bench-dump");
            try {
                while (!java.nio.file.Files.exists(signal)) Thread.sleep(1000);
                java.lang.management.ManagementFactory.getPlatformMXBean(
                    com.sun.management.HotSpotDiagnosticMXBean.class).dumpThreads(
                        "/tmp/bench-threads.txt", com.sun.management.HotSpotDiagnosticMXBean.ThreadDumpFormat.TEXT_PLAIN);
            } catch (Exception ex) { throw new IllegalStateException(ex); }
        });
    }

    """ + signature,
            )
        ],
    )
