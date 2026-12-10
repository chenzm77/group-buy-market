package com.github.chenzm77.order.app.process;

import com.alibaba.fastjson.JSON;
import com.github.chenzm77.order.api.dto.CreateOrderCommandDTO;
import com.github.chenzm77.order.api.dto.CreateOrderItemDTO;
import com.github.chenzm77.order.api.dto.CreateOrderResponseDTO;
import com.github.chenzm77.order.app.pricing.OrderPricingPolicy;
import com.github.chenzm77.order.app.strategy.OrderCreationStrategy;
import com.github.chenzm77.order.app.process.model.NormalizedOrderRequest;
import com.github.chenzm77.order.app.process.model.OrderCreationProcessState;
import com.github.chenzm77.order.app.port.OrderCreationProcessRepository;
import com.github.chenzm77.order.app.acl.GroupBuyProvider;
import com.github.chenzm77.order.app.acl.InventoryProvider;
import com.github.chenzm77.order.app.acl.MarketingProvider;
import com.github.chenzm77.order.domain.order.model.aggregate.Order;
import com.github.chenzm77.order.domain.order.model.entity.OrderItem;
import com.github.chenzm77.order.domain.order.model.valueobject.PriceQuote;
import com.github.chenzm77.order.domain.order.model.valueobject.PriceQuoteItem;
import com.github.chenzm77.order.domain.order.service.OrderDomainService;
import com.github.chenzm77.order.types.common.Constants;
import com.github.chenzm77.order.types.enums.ResponseCode;
import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.common.enums.ErrorCategory;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import jakarta.annotation.Resource;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * 创建订单 TCC 编排器（Application，无 @Transactional）。
 * 规范化 → getOrCreate Process（分配 orderId + 冻结快照）→ 取得执行权（ownerToken+lease）
 * → 顺序 Try（Inventory→Marketing→Groupbuy）→ Commit/Abort（本地短事务 + Outbox）。
 * 技术异常保留 TRYING（可重试）；确定业务失败 ABORT；租约由 Job 兜底。
 */
@Slf4j
@Component
public class OrderCreationTccProcess {

    @Value("${order.creation.lease-seconds:30}")
    private long leaseSeconds = 30;

    @Value("${order.creation.decision-timeout-seconds:300}")
    private long decisionTimeoutSeconds = 300;

    @Resource
    private OrderCreationProcessRepository processRepository;

    @Resource
    private OrderCreationTxSupport txSupport;

    @Resource
    private OrderPricingPolicy pricingPolicy;

    @Resource
    private InventoryProvider inventoryProvider;

    @Resource
    private MarketingProvider marketingProvider;

    @Resource
    private OrderDomainService orderDomainService;

    @Resource
    private List<OrderCreationStrategy> strategies;

    public CreateOrderResponseDTO createOrder(CreateOrderCommandDTO request, Long userId) {
        NormalizedOrderRequest normalized = NormalizedOrderRequest.normalize(request, userId);
        String fingerprint = fingerprint(normalized);
        long now = Instant.now().getEpochSecond();
        String ownerToken = UUID.randomUUID().toString().replace("-", "");

        OrderCreationProcessState process = processRepository.findByRequestId(normalized.getRequestId());
        if (process != null) {
            if (!process.assertSameUserAndFingerprint(userId, fingerprint)) {
                log.warn("event=order.creation.idempotency_conflict orderId={} userId={}", process.getOrderId(), userId);
                throw new AppException(
                        ResponseCode.IDEMPOTENCY_CONFLICT.getCode(),
                        "同一 requestId 携带不同业务参数",
                        ResponseCode.IDEMPOTENCY_CONFLICT.getCategory());
            }
            if (process.isCommitted()) {
                return finishCommitted(process);
            }
            if (process.isAborted()) {
                throw new AppException(
                        ResponseCode.ORDER_CREATION_ABORTED.getCode(),
                        "订单创建已终止（可换 requestId 重试）",
                        ResponseCode.ORDER_CREATION_ABORTED.getCategory());
            }
            if (process.isDecisionExpired(now)) {
                throw new AppException(
                        ResponseCode.ORDER_CREATION_PROCESSING.getCode(),
                        "订单创建已超过决定期限，等待系统收敛",
                        ResponseCode.ORDER_CREATION_PROCESSING.getCategory());
            }
            if (process.hasValidLease(now)) {
                log.debug("event=order.creation.in_progress orderId={}", process.getOrderId());
                throw new AppException(
                        ResponseCode.ORDER_CREATION_PROCESSING.getCode(),
                        "订单创建处理中，请稍后重试",
                        ResponseCode.ORDER_CREATION_PROCESSING.getCategory());
            }
            // 租约过期：CAS 接管
            long newLeaseUntil = Math.min(now + leaseSeconds, process.getDecisionDeadline());
            int acquired = processRepository.tryAcquireExpiredLease(process.getOrderId(), ownerToken,
                    newLeaseUntil, now);
            if (acquired != 1) {
                throw new AppException(
                        ResponseCode.ORDER_CREATION_PROCESSING.getCode(),
                        "订单创建处理中（并发接管），请稍后重试",
                        ResponseCode.ORDER_CREATION_PROCESSING.getCategory());
            }
            process = processRepository.findByOrderId(process.getOrderId());
        } else {
            // 报价（冻结）：Goods 只读 + 券 preview
            PriceQuote quote = pricingPolicy.quote(normalized, userId);
            pricingPolicy.assertPriceUnchanged(quote, normalized.getExpectedPayableAmount());
            long decisionDeadline = now + decisionTimeoutSeconds;
            long leaseUntil = now + leaseSeconds;
            process = txSupport.getOrCreate(normalized, fingerprint, quote, ownerToken, leaseUntil, decisionDeadline);
            if (process.isCommitted()) {
                return finishCommitted(process);
            }
            if (process.isAborted()) {
                throw new AppException(
                        ResponseCode.ORDER_CREATION_ABORTED.getCode(),
                        "订单创建已终止（可换 requestId 重试）",
                        ResponseCode.ORDER_CREATION_ABORTED.getCategory());
            }
            if (!process.isOwnedBy(ownerToken)) {
                throw new AppException(
                        ResponseCode.ORDER_CREATION_PROCESSING.getCode(),
                        "并发请求已建立创建流程，请稍后重试",
                        ResponseCode.ORDER_CREATION_PROCESSING.getCategory());
            }
        }

        Long orderId = process.getOrderId();
        log.debug("event=order.creation.try.started orderId={} userId={}", orderId, userId);
        String stage = "VALIDATE";
        try {
            // ===== 顺序 Try =====
            OrderCreationStrategy strategy = strategyFor(normalized.getOrderType());
            PriceQuote frozen = JSON.parseObject(process.getPriceSnapshotJson(), PriceQuote.class);
            strategy.validate(normalized, frozen);

            List<InventoryProvider.InventoryItem> invItems = new ArrayList<>();
            for (CreateOrderItemDTO item : normalized.getItems()) {
                invItems.add(InventoryProvider.InventoryItem.builder()
                        .skuId(item.getSkuId()).quantity(item.getQuantity()).build());
            }
            renewLeaseOrThrow(process, ownerToken);
            stage = "INVENTORY";
            InventoryProvider.InventoryTryResult inventoryResult = inventoryProvider.tryReserveOrderInventory(
                    orderId, normalized.getSpuId(), normalized.getActivityId(), invItems);
            stage = "LOCAL";
            assertInventoryTryResult(orderId, inventoryResult);
            log.debug("event=order.creation.try.accepted orderId={} participant=inventory", orderId);
            markProgressOrThrow(orderId, ownerToken);

            Long teamId = null;
            Long teamMemberId = null;
            if (normalized.getUserCouponId() != null) {
                renewLeaseOrThrow(process, ownerToken);
                stage = "COUPON";
                MarketingProvider.CouponTryResult couponResult = marketingProvider.tryReserveOrderCoupon(
                        orderId, userId, normalized.getUserCouponId(), normalized.getSpuId(),
                        frozen.goodsDealAmount(), frozen.getCouponDiscountAmount());
                stage = "LOCAL";
                assertCouponTryResult(orderId, normalized.getUserCouponId(),
                        frozen.getCouponDiscountAmount(), couponResult);
                log.debug("event=order.creation.try.accepted orderId={} participant=marketing", orderId);
                markProgressOrThrow(orderId, ownerToken);
            }
            if (Constants.OrderType.GROUP_BUY.equals(normalized.getOrderType())) {
                renewLeaseOrThrow(process, ownerToken);
                stage = "GROUP";
                GroupBuyProvider.GroupTryResult gr = strategy.tryReserveGroup(orderId, normalized, frozen);
                stage = "LOCAL";
                if (gr == null || !Objects.equals(orderId, gr.getOrderId())
                        || !"TRIED".equals(gr.getStatus())
                        || gr.getTeamId() == null || gr.getTeamMemberId() == null) {
                    throw new AppException(
                            ResponseCode.SYSTEM_ERROR.getCode(),
                            "拼团 Try 返回与当前订单不一致",
                            ResponseCode.SYSTEM_ERROR.getCategory());
                }
                teamId = gr.getTeamId();
                teamMemberId = gr.getTeamMemberId();
                log.debug("event=order.creation.try.accepted orderId={} participant=groupbuy", orderId);
                markProgressOrThrow(orderId, ownerToken);
            }

            // ===== Commit：Order+items+COMMITTED+Outbox 同事务 =====
            renewLeaseOrThrow(process, ownerToken);
            List<OrderItem> orderItems = new ArrayList<>();
            if (frozen.getItems() != null) {
                for (PriceQuoteItem qi : frozen.getItems()) {
                    orderItems.add(OrderItem.builder()
                            .skuId(qi.getSkuId()).quantity(qi.getQuantity())
                            .originalUnitPrice(qi.getOriginalUnitPrice()).dealUnitPrice(qi.getDealUnitPrice())
                            .originalSubtotal(qi.getOriginalSubtotal())
                            .activityDiscountSubtotal(qi.getActivityDiscountSubtotal())
                            .dealSubtotal(qi.getDealSubtotal())
                            .build());
                }
            }
            Order order = Order.createDirect(orderId, normalized.getRequestId(), userId,
                    normalized.getOrderType(), normalized.getSpuId(), normalized.getActivityId(),
                    teamId, teamMemberId, normalized.getAddressId(), normalized.getUserCouponId(),
                    frozen, orderItems);
            stage = "COMMIT";
            txSupport.commitOrder(orderId, ownerToken, order, orderItems, teamId, teamMemberId,
                    Instant.now().getEpochSecond());
            log.info("event=order.creation.committed orderId={} userId={}", orderId, userId);

            return CreateOrderResponseDTO.builder()
                    .orderId(orderId).orderNo(order.getOrderNo()).requestId(normalized.getRequestId())
                    .orderType(normalized.getOrderType()).status(Constants.OrderStatus.CREATED)
                    .build();
        } catch (AppException e) {
            if (isDefiniteTryRejection(stage, e)) {
                log.info("event=order.creation.try.rejected orderId={} participant={} code={}", orderId, stage, e.getCode());
                txSupport.abortByOwner(orderId, ownerToken, e.getCode(), e.getInfo(),
                        process.getOrderType(), process.getUserCouponId(), normalized.getActivityId(),
                        Instant.now().getEpochSecond());
            } else {
                recordTechnicalFailure(orderId, ownerToken, e);
            }
            // 不重新包装、不改写参与者错误；异常类型与字段原样向上传播。
            throw e;
        } catch (RuntimeException e) {
            recordTechnicalFailure(orderId, ownerToken, e);
            throw e;
        }
    }

    /**
     * Try 的业务拒绝只按当前调用阶段和已约定错误码判定，不使用异常子类。
     * code 属于各参与者的 RPC 契约；不同服务可能使用相同数字，不能脱离阶段判断。
     * 未知码、技术故障、租约失败及本地提交错误保留 TRYING，不能误发 Cancel。
     */
    private boolean isDefiniteTryRejection(String stage, AppException error) {
        if (error.getCategory() == ErrorCategory.INTERNAL
                || error.getCategory() == ErrorCategory.UNAVAILABLE) {
            return false;
        }
        String code = error.getCode();
        if (code == null)
            return false;
        return switch (stage) {
            case "VALIDATE" -> ResponseCode.INVALID_PARAMETER.getCode().equals(code)
                    || ResponseCode.ACTIVITY_INVALID.getCode().equals(code);
            // 参数错误、库存不足、活动限额不足、库存预留指纹冲突。
            case "INVENTORY" -> switch (code) {
                case "0002", "1002", "2002", "1106" -> true;
                default -> false;
            };
            // 参数错误、券不存在/状态非法/不匹配/过期、券预留指纹冲突。
            case "COUPON" -> switch (code) {
                case "0002", "7003", "7004", "7005", "7006", "4102" -> true;
                default -> false;
            };
            // 参数错误、团不存在/满/过期/不可加入、活动无效、团位预留冲突。
            case "GROUP" -> switch (code) {
                case "0002", "1001", "1002", "1003", "1004", "3001", "4002" -> true;
                default -> false;
            };
            default -> false;
        };
    }

    private void recordTechnicalFailure(Long orderId, String ownerToken, RuntimeException error) {
        try {
            processRepository.markProgress(orderId, ownerToken, Instant.now().getEpochSecond(), error.getMessage());
        } catch (Exception ignored) {
            log.warn("event=order.creation.failure_record.failed orderId={} exceptionType={}",
                    orderId, ignored.getClass().getSimpleName());
            // 保留原始错误，恢复任务仍可根据流程表收敛。
        }
        log.warn("order creation failure, keep TRYING. orderId={}", orderId, error);
    }

    private void assertInventoryTryResult(Long orderId, InventoryProvider.InventoryTryResult result) {
        if (result == null || !Objects.equals(orderId, result.getOrderId())
                || !"RESERVED".equals(result.getStatus())) {
            throw new AppException(
                    ResponseCode.SYSTEM_ERROR.getCode(),
                    "库存 Try 返回与当前订单不一致",
                    ResponseCode.SYSTEM_ERROR.getCategory());
        }
    }

    private void assertCouponTryResult(Long orderId, Long userCouponId, Long expectedDiscount,
                                       MarketingProvider.CouponTryResult result) {
        if (result == null || !Objects.equals(orderId, result.getOrderId())
                || !Objects.equals(userCouponId, result.getUserCouponId())
                || !Objects.equals(expectedDiscount, result.getDiscountAmount())
                || !"RESERVED".equals(result.getStatus())) {
            throw new AppException(
                    ResponseCode.SYSTEM_ERROR.getCode(),
                    "营销 Try 返回与冻结报价不一致",
                    ResponseCode.SYSTEM_ERROR.getCategory());
        }
    }

    private CreateOrderResponseDTO finishCommitted(OrderCreationProcessState process) {
        Order order;
        try {
            order = orderDomainService.getOrder(process.getOrderId());
        } catch (AppException e) {
            log.error("creation process is COMMITTED but order is missing. orderId={} requestId={}",
                    process.getOrderId(), process.getRequestId(), e);
            throw new AppException(
                    ResponseCode.SYSTEM_ERROR.getCode(),
                    "订单创建数据不一致，请联系系统处理",
                    ResponseCode.SYSTEM_ERROR.getCategory());
        }
        log.debug("event=order.creation.reused orderId={}", process.getOrderId());
        return CreateOrderResponseDTO.builder()
                .orderId(process.getOrderId()).orderNo(order.getOrderNo()).requestId(process.getRequestId())
                .orderType(process.getOrderType()).status(order.getStatus())
                .build();
    }

    private void renewLeaseOrThrow(OrderCreationProcessState process, String ownerToken) {
        long now = Instant.now().getEpochSecond();
        if (process.isDecisionExpired(now)) {
            throw new AppException(
                    ResponseCode.ORDER_CREATION_LEASE_LOST.getCode(),
                    "创建流程已超过决定期限 orderId=" + process.getOrderId(),
                    ResponseCode.ORDER_CREATION_LEASE_LOST.getCategory());
        }
        long newLeaseUntil = Math.min(now + leaseSeconds, process.getDecisionDeadline());
        int renewed = processRepository.renewLease(process.getOrderId(), ownerToken, newLeaseUntil, now);
        if (renewed != 1) {
            throw new AppException(
                    ResponseCode.ORDER_CREATION_LEASE_LOST.getCode(),
                    "创建流程租约已失效 orderId=" + process.getOrderId(),
                    ResponseCode.ORDER_CREATION_LEASE_LOST.getCategory());
        }
    }

    private void markProgressOrThrow(Long orderId, String ownerToken) {
        long now = Instant.now().getEpochSecond();
        int updated = processRepository.markProgress(orderId, ownerToken, now, null);
        if (updated != 1) {
            throw new AppException(
                    ResponseCode.ORDER_CREATION_LEASE_LOST.getCode(),
                    "创建流程执行权已丢失 orderId=" + orderId,
                    ResponseCode.ORDER_CREATION_LEASE_LOST.getCategory());
        }
    }

    private String fingerprint(NormalizedOrderRequest req) {
        String itemsPart = req.getItems().stream()
                .map(i -> i.getSkuId() + ":" + i.getQuantity())
                .collect(java.util.stream.Collectors.joining(","));
        String canonical = "v1|userId=" + req.getUserId() + "|spuId=" + req.getSpuId()
                + "|items=" + itemsPart
                + "|addressId=" + req.getAddressId() + "|orderType=" + req.getOrderType()
                + "|activityId=" + req.getActivityId() + "|groupAction=" + req.getGroupAction()
                + "|teamId=" + req.getTeamId() + "|userCouponId=" + req.getUserCouponId()
                + "|expectedPayableAmount=" + req.getExpectedPayableAmount();
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(canonical.getBytes(StandardCharsets.UTF_8));
            StringBuilder result = new StringBuilder(bytes.length * 2);
            for (byte value : bytes) {
                result.append(String.format("%02x", value));
            }
            return result.toString();
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 is unavailable", e);
        }
    }

    private OrderCreationStrategy strategyFor(String orderType) {
        if (strategies != null) {
            for (OrderCreationStrategy s : strategies) {
                if (s.orderType().equals(orderType)) {
                    return s;
                }
            }
        }
        throw new AppException(
                ResponseCode.INVALID_PARAMETER.getCode(),
                "不支持的订单类型: " + orderType,
                ResponseCode.INVALID_PARAMETER.getCategory());
    }
}
