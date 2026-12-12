package com.github.chenzm77.order.app.port;

import com.github.chenzm77.order.app.process.model.OrderCreationProcessState;

import java.util.List;

/** 订单创建流程仓储端口（实现 Infrastructure） */
public interface OrderCreationProcessRepository {

    OrderCreationProcessState findByRequestId(String requestId);

    OrderCreationProcessState findByRequestIdForUpdate(String requestId);

    OrderCreationProcessState findByOrderId(Long orderId);

    /** 首次 getOrCreate：同 requestId 并发唯一键仲裁 */
    boolean saveIfAbsent(OrderCreationProcessState process);

    /** 完整乐观更新（version CAS） */
    int update(OrderCreationProcessState process);

    /** 接管过期租约：status=TRYING AND lease_until<now，newOwner/新租约，version+1 */
    int tryAcquireExpiredLease(Long orderId, String newOwner, long newLeaseUntil, long nowSeconds);

    /** 续租：status=TRYING AND owner_token=owner，version+1 */
    int renewLease(Long orderId, String owner, long newLeaseUntil, long nowSeconds);

    /** 推进进度：status=TRYING AND owner_token=owner，version+1 */
    int markProgress(Long orderId, String owner, long nowSeconds, String technicalError);

    /** 提交：status=TRYING AND owner_token AND lease_until>=now -> COMMITTED，version+1 */
    int casToCommitted(Long orderId, String owner, long nowSeconds);

    /** 前台 Abort：status=TRYING AND owner_token -> ABORTED */
    int casToAbortedByOwner(Long orderId, String owner, String code, String reason, long nowSeconds);

    /** 后台 Abort：status=TRYING AND lease_until<now AND decision_deadline<=now -> ABORTED */
    int casToAbortedByRecovery(Long orderId, String code, String reason, long nowSeconds);

    /** RecoveryJob 扫描 */
    List<OrderCreationProcessState> findRecoverable(long nowSeconds, long afterOrderId, int limit);
}
