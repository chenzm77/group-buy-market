package com.github.chenzm77.order.app.service;

import com.github.chenzm77.order.api.dto.CreateOrderCommandDTO;
import com.github.chenzm77.order.api.dto.CreateOrderResponseDTO;
import com.github.chenzm77.order.app.message.CancelUnpaidOrderMessage;
import com.github.chenzm77.order.domain.acl.GroupBuyProvider;
import com.github.chenzm77.order.domain.acl.GroupBuyProvider.OccupyResult;
import com.github.chenzm77.order.domain.acl.InventoryProvider;
import com.github.chenzm77.order.domain.acl.MarketingProvider;
import com.github.chenzm77.order.domain.event.DomainEventPublisher;
import com.github.chenzm77.order.domain.order.model.aggregate.Order;
import com.github.chenzm77.order.domain.order.repository.OrderRepository;
import com.github.chenzm77.order.domain.pricing.PriceChangedException;
import com.github.chenzm77.order.domain.pricing.PriceQuote;
import com.github.chenzm77.order.domain.service.saga.model.aggregate.OrderCreateSaga;
import com.github.chenzm77.order.domain.service.saga.repository.OrderCreateSagaRepository;
import com.github.chenzm77.order.types.common.Constants;
import com.github.chenzm77.order.types.enums.ResponseCode;
import com.github.chenzm77.order.types.exception.AppException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.util.Arrays;
import java.util.List;

/**
 * v2.1：订单创建 Saga 编排（requestId 幂等 + 固定顺序 + 逆序补偿 + 崩溃恢复）。
 *
 * 正向（阶段 5-A 计价前置）：权威计价（STARTED）→ inventory.reserve → groupbuy.reserve
 * → 创建 CREATING order（落价格快照）→ inventory.bind → groupbuy.bind → CREATED。
 * 零元订单（payableAmount=0）：Saga 完成后由本地幂等零元完成分支直接推进支付后副作用。
 * 逆序补偿：groupbuy.cancel → inventory.cancel → order CREATE_FAILED。
 * PRICE_CHANGED 在 STARTED 阶段抛出，未创建任何资源预留，不进入补偿。
 */
@Slf4j
@Service
public class OrderCreateSagaApplicationService {

    private static final List<String> PHASE_ORDER = Arrays.asList(
            Constants.SagaPhase.STARTED,
            Constants.SagaPhase.COUPON_RESERVED,
            Constants.SagaPhase.INVENTORY_RESERVED,
            Constants.SagaPhase.GROUP_RESERVED,
            Constants.SagaPhase.ORDER_CREATED,
            Constants.SagaPhase.RESOURCES_BINDING,
            Constants.SagaPhase.COMPLETED);

    @Resource
    private OrderCreateSagaRepository sagaRepository;

    @Resource
    private OrderRepository orderRepository;

    @Resource
    private OrderPricingService orderPricingService;

    @Resource
    private InventoryProvider inventoryProvider;

    @Resource
    private GroupBuyProvider groupBuyProvider;

    @Resource
    private MarketingProvider marketingProvider;

    @Resource
    private DomainEventPublisher domainEventPublisher;

    /** 零元订单完成分支复用支付成功副作用编排；@Lazy 打破与 OrderApplicationService 的循环依赖 */
    @Lazy
    @Resource
    private OrderApplicationService orderApplicationService;

    @Transactional
    public CreateOrderResponseDTO createOrder(CreateOrderCommandDTO request, Long userId) {
        // 1. requestId 幂等
        OrderCreateSaga saga = sagaRepository.findByRequestId(request.getRequestId());
        if (saga != null) {
            if (saga.isCompleted() && saga.getOrderId() != null) {
                Order o = orderRepository.findById(saga.getOrderId());
                if (o != null) {
                    return toResponse(o);
                }
            }
            if (saga.isCompensating()) {
                compensate(saga);
                throw new AppException("SAGA_COMPENSATING", "订单创建正在回滚");
            }
            // 正在执行/已失败：校验指纹，参数不同则冲突
            checkFingerprint(saga, request);
            if (Constants.SagaStatus.FAILED.equals(saga.getSagaStatus())) {
                throw new AppException("SAGA_FAILED", "订单创建失败: " + saga.getLastError());
            }
        } else {
            // 新建 Saga
            saga = OrderCreateSaga.builder()
                    .requestId(request.getRequestId())
                    .userId(userId)
                    .orderType(request.getOrderType())
                    .requestFingerprint(fingerprint(request))
                    .build();
            saga.started();
            sagaRepository.save(saga);
        }

        try {
            return executeSaga(saga, request, userId);
        } catch (PriceChangedException e) {
            // 价格变化：报价发生在 STARTED（未创建任何预留），不进入补偿
            throw e;
        } catch (AppException e) {
            compensate(saga);
            throw e;
        } catch (Exception e) {
            log.error("createOrder saga failed requestId={}", request.getRequestId(), e);
            compensate(saga);
            throw new AppException(ResponseCode.SYSTEM_ERROR.getCode(), "下单失败");
        }
    }

    /** 正向流程（按 current_phase 恢复续跑） */
    private CreateOrderResponseDTO executeSaga(OrderCreateSaga saga, CreateOrderCommandDTO request, Long userId) {
        int currentIdx = PHASE_ORDER.indexOf(saga.getCurrentPhase());
        boolean isGroupBuy = Constants.OrderType.GROUP_BUY.equals(request.getOrderType());
        PriceQuote quote = null;

        // ---- 权威计价 + 期望金额校验（仅全新/STARTED；已预留资源后不重算期望金额） ----
        if (currentIdx <= PHASE_ORDER.indexOf(Constants.SagaPhase.STARTED)) {
            quote = orderPricingService.quote(request, userId);
            orderPricingService.assertPriceUnchanged(quote, request.getExpectedPayableAmount());
        }

        // ---- marketing.reserveCoupon（可选；失败不占资源） ----
        if (request.getUserCouponId() != null
                && currentIdx < PHASE_ORDER.indexOf(Constants.SagaPhase.COUPON_RESERVED)) {
            if (quote == null) {
                quote = orderPricingService.quote(request, userId);
            }
            // baseAmount 用商品活动后金额；券优惠不得超过该金额
            marketingProvider.reserveCoupon(request.getRequestId(), userId, request.getUserCouponId(),
                    request.getSpuId(), quote.goodsDealAmount());
            saga.setUserCouponId(request.getUserCouponId());
            saga.markPhase(Constants.SagaPhase.COUPON_RESERVED);
            sagaRepository.update(saga);
            currentIdx = PHASE_ORDER.indexOf(Constants.SagaPhase.COUPON_RESERVED);
        }

        // ---- inventory.reserve ----
        if (currentIdx < PHASE_ORDER.indexOf(Constants.SagaPhase.INVENTORY_RESERVED)) {
            Long oiId = inventoryProvider.reserveInventory(
                    request.getRequestId(), request.getSkuId(), request.getActivityId(), request.getQuantity());
            saga.setOrderInventoryId(oiId);
            saga.markPhase(Constants.SagaPhase.INVENTORY_RESERVED);
            sagaRepository.update(saga);
            currentIdx = PHASE_ORDER.indexOf(Constants.SagaPhase.INVENTORY_RESERVED);
        }

        // ---- groupbuy.reserve（拼团；恢复路径需要 groupSize 时重算 quote，不校验期望金额） ----
        if (isGroupBuy && currentIdx < PHASE_ORDER.indexOf(Constants.SagaPhase.GROUP_RESERVED)) {
            if (quote == null) {
                quote = orderPricingService.quote(request, userId);
            }
            Integer targetCount = null;
            if (Constants.GroupAction.OPEN_TEAM.equals(request.getGroupAction())) {
                if (quote.getGroupSize() == null || quote.getGroupSize() <= 0) {
                    throw new AppException(ResponseCode.ACTIVITY_INVALID.getCode(), "活动缺少成团人数配置");
                }
                targetCount = quote.getGroupSize();
            }
            OccupyResult r = groupBuyProvider.occupyTeamSeat(
                    request.getRequestId(), userId, request.getActivityId(), request.getSkuId(),
                    request.getGroupAction(), request.getTeamId(), targetCount, 900L);
            saga.setTeamId(r.getTeamId());
            saga.setTeamMemberId(r.getTeamMemberId());
            saga.markPhase(Constants.SagaPhase.GROUP_RESERVED);
            sagaRepository.update(saga);
            currentIdx = PHASE_ORDER.indexOf(Constants.SagaPhase.GROUP_RESERVED);
        }

        // ---- 本地创建 CREATING order（落权威价格快照；券优惠以预留后的权威金额为准） ----
        Order order = null;
        if (saga.getOrderId() != null) {
            order = orderRepository.findById(saga.getOrderId());
        }
        if (currentIdx < PHASE_ORDER.indexOf(Constants.SagaPhase.ORDER_CREATED) || order == null) {
            if (quote == null) {
                // 恢复路径：以当前权威价格生成快照（不校验客户端期望金额）
                quote = orderPricingService.quote(request, userId);
            }
            PriceQuote snapshotQuote;
            if (request.getUserCouponId() != null) {
                // 券预留后的权威优惠（RESERVING 券不可再 preview）；预留不存在则下单失败并补偿
                Long reservedDiscount = marketingProvider.queryCouponReservationDiscount(request.getRequestId());
                if (reservedDiscount == null) {
                    throw new AppException(ResponseCode.SYSTEM_ERROR.getCode(), "券预留不存在或已过期");
                }
                snapshotQuote = orderPricingService.quoteWithCouponDiscount(request, userId, reservedDiscount);
            } else {
                snapshotQuote = quote;
            }
            order = Order.createCreating(
                    request.getRequestId(), userId, request.getOrderType(), request.getSpuId(), request.getSkuId(),
                    request.getActivityId(), saga.getTeamId(), saga.getTeamMemberId(),
                    request.getQuantity(), snapshotQuote.getPayableAmount(), request.getAddressId());
            order.setUserCouponId(request.getUserCouponId());
            order.applyPrice(snapshotQuote);
            orderRepository.save(order);
            saga.setOrderId(order.getId());
            saga.markPhase(Constants.SagaPhase.ORDER_CREATED);
            sagaRepository.update(saga);
            currentIdx = PHASE_ORDER.indexOf(Constants.SagaPhase.ORDER_CREATED);
        }

        // ---- inventory.bind + groupbuy.bind + marketing.bind ----
        if (currentIdx < PHASE_ORDER.indexOf(Constants.SagaPhase.RESOURCES_BINDING)) {
            inventoryProvider.bindOrderInventory(request.getRequestId(), saga.getOrderId());
            if (isGroupBuy) {
                groupBuyProvider.bindGroupOrder(request.getRequestId(), saga.getOrderId());
            }
            if (request.getUserCouponId() != null) {
                // coupon bind 失败不得返回成功：抛异常进入补偿
                marketingProvider.bindCouponOrder(request.getRequestId(), saga.getOrderId());
            }
            saga.markPhase(Constants.SagaPhase.RESOURCES_BINDING);
            sagaRepository.update(saga);
            currentIdx = PHASE_ORDER.indexOf(Constants.SagaPhase.RESOURCES_BINDING);
        }

        // ---- order CREATED + Saga COMPLETED ----
        if (currentIdx < PHASE_ORDER.indexOf(Constants.SagaPhase.COMPLETED)) {
            int updated = orderRepository.casUpdateStatus(order.getId(),
                    Constants.OrderStatus.CREATING, Constants.OrderStatus.CREATED);
            if (updated != 1) {
                throw new AppException(ResponseCode.ORDER_STATUS_INVALID.getCode(), "订单状态推进失败");
            }
            saga.completed();
            sagaRepository.update(saga);
            currentIdx = PHASE_ORDER.indexOf(Constants.SagaPhase.COMPLETED);
        }

        // ---- 零元订单：Saga 完成后本地幂等完成（不创建支付单） ----
        if (order != null && order.isZeroPay()) {
            orderApplicationService.completeZeroPayOrder(order.getId());
            Order latest = orderRepository.findById(order.getId());
            return toResponse(latest != null ? latest : order);
        }

        // ---- 非零元：15 分钟延时关单 ----
        long deadlineAtMs = (order.getCreateTime() + 15 * 60) * 1000L;
        domainEventPublisher.sendDelayMessage(Constants.MqTopic.ORDER_DELAY_COMMAND,
                CancelUnpaidOrderMessage.builder()
                        .orderId(order.getId())
                        .expectedStatus(Constants.OrderStatus.CREATED)
                        .deadlineAt(deadlineAtMs)
                        .build(),
                15 * 60);

        return CreateOrderResponseDTO.builder()
                .orderId(order.getId()).requestId(order.getRequestId())
                .orderType(order.getOrderType()).status(Constants.OrderStatus.CREATED).build();
    }

    /** 逆序补偿：groupbuy.cancel → inventory.cancel → order CREATE_FAILED；任一失败留在 COMPENSATING 供扫描重试 */
    private void compensate(OrderCreateSaga saga) {
        if (!Constants.SagaStatus.COMPENSATING.equals(saga.getSagaStatus())) {
            saga.startCompensate("create failed");
            sagaRepository.update(saga);
        }
        try {
            if (saga.getTeamMemberId() != null || (saga.getOrderType() != null && Constants.OrderType.GROUP_BUY.equals(saga.getOrderType()))) {
                try {
                    groupBuyProvider.cancelGroupReservation(saga.getRequestId(), "SAGA_COMPENSATE");
                } catch (Exception e) {
                    log.error("compensate group cancel failed requestId={}", saga.getRequestId(), e);
                    return; // 留在 COMPENSATING
                }
            }
            if (saga.getOrderInventoryId() != null) {
                try {
                    inventoryProvider.cancelInventoryReservation(saga.getRequestId(), "SAGA_COMPENSATE");
                } catch (Exception e) {
                    log.error("compensate inventory cancel failed requestId={}", saga.getRequestId(), e);
                    return; // 留在 COMPENSATING
                }
            }
            // 逆序补偿最后一环：释放券预留（仅当券已预留）
            if (saga.getUserCouponId() != null) {
                try {
                    marketingProvider.releaseCouponReservation(saga.getRequestId(), "SAGA_COMPENSATE");
                } catch (Exception e) {
                    log.error("compensate coupon release failed requestId={}", saga.getRequestId(), e);
                    return; // 留在 COMPENSATING
                }
            }
            if (saga.getOrderId() != null) {
                orderRepository.casUpdateStatus(saga.getOrderId(),
                        Constants.OrderStatus.CREATING, Constants.OrderStatus.CREATE_FAILED);
            }
            saga.compensated();
            sagaRepository.update(saga);
        } catch (Exception e) {
            log.error("compensate saga failed requestId={}", saga.getRequestId(), e);
        }
    }

    /** 继续补偿（扫描器调用）：COMPENSATING 的 Saga 重试逆序补偿 */
    @Transactional
    public void retryCompensate(String requestId) {
        OrderCreateSaga saga = sagaRepository.findByRequestId(requestId);
        if (saga != null && saga.isCompensating()) {
            compensate(saga);
        }
    }

    private String fingerprint(CreateOrderCommandDTO request) {
        return request.getSpuId() + ":" + request.getSkuId() + ":" + request.getActivityId() + ":"
                + request.getQuantity() + ":" + request.getOrderType() + ":" + request.getGroupAction()
                + ":coupon=" + request.getUserCouponId();
    }

    private void checkFingerprint(OrderCreateSaga saga, CreateOrderCommandDTO request) {
        String fp = fingerprint(request);
        if (saga.getRequestFingerprint() != null && !saga.getRequestFingerprint().equals(fp)) {
            throw new AppException("IDEMPOTENCY_CONFLICT", "同一 requestId 携带不同业务参数");
        }
    }

    private CreateOrderResponseDTO toResponse(Order o) {
        return CreateOrderResponseDTO.builder()
                .orderId(o.getId()).requestId(o.getRequestId())
                .orderType(o.getOrderType()).status(o.getStatus()).build();
    }
}
