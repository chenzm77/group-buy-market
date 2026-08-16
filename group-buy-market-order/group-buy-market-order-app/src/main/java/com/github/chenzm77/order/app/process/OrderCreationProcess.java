package com.github.chenzm77.order.app.process;

import com.github.chenzm77.order.api.dto.CreateOrderCommandDTO;
import com.github.chenzm77.order.api.dto.CreateOrderResponseDTO;
import com.github.chenzm77.order.app.pricing.OrderPricingPolicy;
import com.github.chenzm77.order.app.strategy.OrderCreationStrategy;
import com.github.chenzm77.order.domain.acl.GroupBuyProvider.OccupyResult;
import com.github.chenzm77.order.domain.acl.InventoryProvider;
import com.github.chenzm77.order.domain.acl.MarketingProvider;
import com.github.chenzm77.order.domain.order.model.aggregate.Order;
import com.github.chenzm77.order.domain.order.repository.OrderRepository;
import com.github.chenzm77.order.domain.pricing.PriceQuote;
import com.github.chenzm77.order.app.process.model.OrderCreationSaga;
import com.github.chenzm77.order.types.common.Constants;
import com.github.chenzm77.order.types.enums.ResponseCode;
import com.github.chenzm77.order.types.exception.AppException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Application-level process manager for the create-order use case.
 *
 * <p>This class deliberately has no transaction annotation. It calls remote
 * services, while {@link OrderCreationTransactions} commits each local
 * checkpoint in an independent short transaction.</p>
 */
@Slf4j
@Component
public class OrderCreationProcess {

    private static final String COMPENSATION_REASON = "ORDER_CREATION_SAGA";

    @Resource
    private OrderCreationTransactions transactions;

    @Resource
    private OrderRepository orderRepository;

    @Resource
    private OrderPricingPolicy pricingPolicy;

    @Resource
    private InventoryProvider inventoryProvider;

    @Resource
    private MarketingProvider marketingProvider;

    @Resource
    private List<OrderCreationStrategy> strategies;

    public CreateOrderResponseDTO createOrder(CreateOrderCommandDTO request, Long userId) {
        validateIdentity(request, userId);
        OrderCreationStrategy strategy = strategyFor(request.getOrderType());
        String fingerprint = fingerprint(request, userId);
        OrderCreationSaga saga = transactions.getOrCreate(
                request.getRequestId(), userId, request.getOrderType(),
                request.getUserCouponId(), fingerprint);
        assertSameRequest(saga, request, userId, fingerprint);

        if (saga.isCompleted()) {
            return finishCompletedOrder(saga);
        }
        if (saga.isCompensating()) {
            retryCompensation(saga.getRequestId());
            throw new AppException("SAGA_COMPENSATING", "Order creation is being compensated");
        }
        if (saga.isCompensated()) {
            throw new AppException("SAGA_COMPENSATED", "This order creation has already been rolled back");
        }
        if (!saga.isRunning()) {
            throw new AppException("SAGA_STATUS_INVALID", "Unsupported Saga status: " + saga.getStatus());
        }

        Order order;
        try {
            order = executeForward(saga, request, userId, strategy);
        } catch (Exception error) {
            log.error("Order creation failed, requestId={}", request.getRequestId(), error);
            compensate(request.getRequestId(), errorMessage(error));
            throw rethrow(error);
        }

        return finishOrder(order);
    }

    /** Called by the scheduled compensation job. */
    public void retryCompensation(String requestId) {
        compensate(requestId, "Retry unfinished compensation");
    }

    private Order executeForward(OrderCreationSaga saga, CreateOrderCommandDTO request, Long userId,
                                 OrderCreationStrategy strategy) {
        PriceQuote quote = quoteForCurrentCheckpoint(saga, request, userId);
        strategy.validate(request, quote);
        pricingPolicy.assertPriceUnchanged(quote, request.getExpectedPayableAmount());

        if (request.getUserCouponId() != null
                && !saga.hasCompleted(Constants.OrderCreationStep.COUPON_RESERVED)) {
            marketingProvider.reserveCoupon(
                    request.getRequestId(), userId, request.getUserCouponId(),
                    request.getSpuId(), quote.goodsDealAmount());
            saga = transactions.checkpoint(request.getRequestId(),
                    Constants.OrderCreationStep.COUPON_RESERVED,
                    current -> current.setUserCouponId(request.getUserCouponId()));
            quote = quoteForCurrentCheckpoint(saga, request, userId);
            pricingPolicy.assertPriceUnchanged(quote, request.getExpectedPayableAmount());
        }

        if (!saga.hasCompleted(Constants.OrderCreationStep.INVENTORY_RESERVED)) {
            Long reservationId = inventoryProvider.reserveInventory(
                    request.getRequestId(), request.getSkuId(),
                    request.getActivityId(), request.getQuantity());
            saga = transactions.checkpoint(request.getRequestId(),
                    Constants.OrderCreationStep.INVENTORY_RESERVED,
                    current -> current.setOrderInventoryId(reservationId));
        }

        boolean groupBuy = Constants.OrderType.GROUP_BUY.equals(request.getOrderType());
        if (groupBuy && !saga.hasCompleted(Constants.OrderCreationStep.GROUP_RESERVED)) {
            OccupyResult occupied = strategy.reserveGroup(request, userId, quote);
            saga = transactions.checkpoint(request.getRequestId(),
                    Constants.OrderCreationStep.GROUP_RESERVED,
                    current -> {
                        current.setTeamId(occupied.getTeamId());
                        current.setTeamMemberId(occupied.getTeamMemberId());
                    });
        }

        Order order;
        if (!saga.hasCompleted(Constants.OrderCreationStep.ORDER_CREATED) || saga.getOrderId() == null) {
            quote = quoteForCurrentCheckpoint(saga, request, userId);
            pricingPolicy.assertPriceUnchanged(quote, request.getExpectedPayableAmount());
            Order candidate = Order.createCreating(
                    request.getRequestId(), userId, request.getOrderType(),
                    request.getSpuId(), request.getSkuId(), request.getActivityId(),
                    saga.getTeamId(), saga.getTeamMemberId(), request.getQuantity(),
                    quote.getPayableAmount(), request.getAddressId());
            candidate.setUserCouponId(request.getUserCouponId());
            candidate.applyPrice(quote);
            order = transactions.createOrderAndCheckpoint(request.getRequestId(), candidate);
            saga = transactions.find(request.getRequestId());
        } else {
            order = requireOrder(saga.getOrderId());
        }

        if (!saga.hasCompleted(Constants.OrderCreationStep.RESOURCES_BINDING)) {
            inventoryProvider.bindOrderInventory(request.getRequestId(), order.getId());
            strategy.bindGroup(request.getRequestId(), order.getId());
            if (request.getUserCouponId() != null) {
                marketingProvider.bindCouponOrder(request.getRequestId(), order.getId());
            }
            transactions.checkpoint(request.getRequestId(),
                    Constants.OrderCreationStep.RESOURCES_BINDING, current -> { });
        }

        return transactions.completeCreation(request.getRequestId());
    }

    private PriceQuote quoteForCurrentCheckpoint(OrderCreationSaga saga,
                                                 CreateOrderCommandDTO request,
                                                 Long userId) {
        if (request.getUserCouponId() == null
                || !saga.hasCompleted(Constants.OrderCreationStep.COUPON_RESERVED)) {
            return pricingPolicy.quote(request, userId);
        }
        Long reservedDiscount = marketingProvider.queryCouponReservationDiscount(request.getRequestId());
        if (reservedDiscount == null) {
            throw new AppException(ResponseCode.SYSTEM_ERROR.getCode(),
                    "Coupon reservation is missing or expired");
        }
        return pricingPolicy.quoteWithCouponDiscount(request, userId, reservedDiscount);
    }

    /**
     * Compensation is requestId based on purpose. A remote call can succeed while
     * its response or local checkpoint is lost, so null local resource IDs must
     * never be interpreted as proof that there is nothing to cancel.
     */
    private void compensate(String requestId, String cause) {
        OrderCreationSaga saga;
        try {
            saga = transactions.beginCompensation(requestId, cause);
        } catch (Exception startError) {
            log.error("Could not persist COMPENSATING state, requestId={}", requestId, startError);
            return;
        }
        if (saga.isCompleted() || saga.isCompensated()) {
            return;
        }

        List<String> failures = new ArrayList<>();
        OrderCreationStrategy strategy = strategyFor(saga.getOrderType());
        runCompensation("order type", failures,
                () -> strategy.compensateGroup(requestId, COMPENSATION_REASON));
        runCompensation("inventory", failures,
                () -> inventoryProvider.cancelInventoryReservation(requestId, COMPENSATION_REASON));
        if (saga.getUserCouponId() != null) {
            runCompensation("coupon", failures,
                    () -> marketingProvider.releaseCouponReservation(requestId, COMPENSATION_REASON));
        }

        if (!failures.isEmpty()) {
            String error = String.join("; ", failures);
            try {
                transactions.recordCompensationFailure(requestId, error);
            } catch (Exception recordError) {
                log.error("Failed to record compensation error, requestId={}", requestId, recordError);
            }
            log.warn("Order creation compensation incomplete, requestId={}, failures={}", requestId, error);
            return;
        }
        try {
            transactions.completeCompensation(requestId);
        } catch (Exception error) {
            log.error("Failed to persist completed compensation, requestId={}", requestId, error);
            try {
                transactions.recordCompensationFailure(requestId,
                        "local completion: " + errorMessage(error));
            } catch (Exception recordError) {
                log.error("Failed to record compensation error, requestId={}", requestId, recordError);
            }
        }
    }

    private void runCompensation(String resource, List<String> failures, Runnable action) {
        try {
            action.run();
        } catch (Exception error) {
            failures.add(resource + ": " + errorMessage(error));
            log.error("Order creation compensation failed for {}", resource, error);
        }
    }

    private CreateOrderResponseDTO finishCompletedOrder(OrderCreationSaga saga) {
        Order order = requireOrder(saga.getOrderId());
        if (!Objects.equals(order.getUserId(), saga.getUserId())) {
            throw new AppException("SAGA_ORDER_MISMATCH", "Saga and order ownership do not match");
        }
        return finishOrder(order);
    }

    private CreateOrderResponseDTO finishOrder(Order order) {
        return CreateOrderResponseDTO.builder()
                .orderId(order.getId())
                .requestId(order.getRequestId())
                .orderType(order.getOrderType())
                .status(order.getStatus())
                .build();
    }

    private void validateIdentity(CreateOrderCommandDTO request, Long userId) {
        if (request == null || request.getRequestId() == null || request.getRequestId().trim().isEmpty()) {
            throw new AppException(ResponseCode.INVALID_PARAMETER.getCode(), "requestId is required");
        }
        if (userId == null) {
            throw new AppException(ResponseCode.INVALID_PARAMETER.getCode(), "userId is required");
        }
    }

    private void assertSameRequest(OrderCreationSaga saga, CreateOrderCommandDTO request,
                                   Long userId, String fingerprint) {
        if (!Objects.equals(saga.getUserId(), userId)) {
            throw new AppException("IDEMPOTENCY_CONFLICT", "requestId belongs to another user");
        }
        if (!Objects.equals(saga.getRequestFingerprint(), fingerprint)) {
            throw new AppException("IDEMPOTENCY_CONFLICT",
                    "The same requestId carries different order parameters");
        }
    }

    private String fingerprint(CreateOrderCommandDTO request, Long userId) {
        String canonical = "userId=" + userId
                + "|spuId=" + request.getSpuId()
                + "|skuId=" + request.getSkuId()
                + "|activityId=" + request.getActivityId()
                + "|quantity=" + request.getQuantity()
                + "|expectedPayableAmount=" + request.getExpectedPayableAmount()
                + "|addressId=" + request.getAddressId()
                + "|orderType=" + request.getOrderType()
                + "|teamId=" + request.getTeamId()
                + "|groupAction=" + request.getGroupAction()
                + "|userCouponId=" + request.getUserCouponId();
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(canonical.getBytes(StandardCharsets.UTF_8));
            StringBuilder result = new StringBuilder(bytes.length * 2);
            for (byte value : bytes) {
                result.append(String.format("%02x", value));
            }
            return result.toString();
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }

    private Order requireOrder(Long orderId) {
        Order order = orderId == null ? null : orderRepository.findById(orderId);
        if (order == null) {
            throw new AppException(ResponseCode.ORDER_NOT_FOUND.getCode(),
                    ResponseCode.ORDER_NOT_FOUND.getInfo());
        }
        return order;
    }

    private RuntimeException rethrow(Exception error) {
        if (error instanceof RuntimeException) {
            return (RuntimeException) error;
        }
        return new AppException(ResponseCode.SYSTEM_ERROR.getCode(), "Order creation failed");
    }

    private String errorMessage(Throwable error) {
        String message = error.getMessage();
        return message == null || message.trim().isEmpty()
                ? error.getClass().getSimpleName() : message;
    }

    private OrderCreationStrategy strategyFor(String orderType) {
        if (strategies != null) {
            for (OrderCreationStrategy strategy : strategies) {
                if (strategy.orderType().equals(orderType)) {
                    return strategy;
                }
            }
        }
        throw new AppException(ResponseCode.INVALID_PARAMETER.getCode(),
                "不支持的订单类型: " + orderType);
    }
}
