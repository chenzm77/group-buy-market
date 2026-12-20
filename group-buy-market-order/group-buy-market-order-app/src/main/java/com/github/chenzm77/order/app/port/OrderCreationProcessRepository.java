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

    /** 仅在持有有效租约时续租，同时记录进度、清除上次技术错误 */
    int renewLease(Long orderId, String owner, long newLeaseUntil, long nowSeconds);

    /** 持有有效租约时记录技术错误，不延长租期 */
    int markProgress(Long orderId, String owner, long nowSeconds, String technicalError);

    /** 提交：status=TRYING AND owner_token AND lease_until>=now -> COMMITTED，version+1 */
    int casToCommitted(Long orderId, String owner, long nowSeconds);

    /** 仅允许持有有效租约的实例在决策期限内终止流程 */
    int casToAbortedByOwner(Long orderId, String owner, String code, String reason, long nowSeconds);

    /** 后台 Abort：status=TRYING AND lease_until<now AND decision_deadline<=now -> ABORTED */
    int casToAbortedByRecovery(Long orderId, String code, String reason, long nowSeconds);

    /** RecoveryJob 扫描 */
    List<OrderCreationProcessState> findRecoverable(long nowSeconds, long afterOrderId, int limit);
}
