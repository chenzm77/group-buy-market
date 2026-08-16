package com.github.chenzm77.order.app.process.model;

import com.github.chenzm77.order.types.common.Constants;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;

/**
 * Persistent state of one order-creation process.
 *
 * <p>The row is both the request-id idempotency record and the durable checkpoint
 * used by the application-level Saga coordinator. {@code lastCompletedStep}
 * records forward progress; {@code status} records whether the process is still
 * running, completed, or compensating. Entering compensation therefore never
 * erases the last durable forward checkpoint.</p>
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrderCreationSaga implements Serializable {

    private static final long serialVersionUID = 1L;

    private static final List<String> FORWARD_STEPS = Arrays.asList(
            Constants.OrderCreationStep.STARTED,
            Constants.OrderCreationStep.COUPON_RESERVED,
            Constants.OrderCreationStep.INVENTORY_RESERVED,
            Constants.OrderCreationStep.GROUP_RESERVED,
            Constants.OrderCreationStep.ORDER_CREATED,
            Constants.OrderCreationStep.RESOURCES_BINDING,
            Constants.OrderCreationStep.COMPLETED);

    private Long id;
    private String requestId;
    private Long orderId;
    private Long userId;
    private String orderType;
    private Long orderInventoryId;
    private Long teamId;
    private Long teamMemberId;
    /** The selected coupon is stored before the first remote call. */
    private Long userCouponId;
    private String lastCompletedStep;
    private String status;
    private String requestFingerprint;
    private String lastError;
    private Integer retryCount;
    private Long version;
    private Long createTime;
    private Long updateTime;

    public static OrderCreationSaga start(String requestId, Long userId, String orderType,
                                          Long userCouponId, String requestFingerprint) {
        long now = Instant.now().getEpochSecond();
        return OrderCreationSaga.builder()
                .requestId(requestId)
                .userId(userId)
                .orderType(orderType)
                .userCouponId(userCouponId)
                .lastCompletedStep(Constants.OrderCreationStep.STARTED)
                .status(Constants.OrderCreationSagaStatus.STARTED)
                .requestFingerprint(requestFingerprint)
                .retryCount(0)
                .version(0L)
                .createTime(now)
                .updateTime(now)
                .build();
    }

    public void completeForwardStep(String step) {
        if (stepRank(step) < stepRank(lastCompletedStep)) {
            throw new IllegalArgumentException("Saga step cannot move backwards: " + step);
        }
        this.lastCompletedStep = step;
        touch();
    }

    public boolean hasCompleted(String step) {
        return stepRank(lastCompletedStep) >= stepRank(step);
    }

    public void complete() {
        completeForwardStep(Constants.OrderCreationStep.COMPLETED);
        this.status = Constants.OrderCreationSagaStatus.COMPLETED;
        this.lastError = null;
    }

    public void beginCompensation(String error) {
        this.status = Constants.OrderCreationSagaStatus.COMPENSATING;
        this.lastError = truncate(error);
        touch();
    }

    public void recordCompensationFailure(String error) {
        this.retryCount = (retryCount == null ? 0 : retryCount) + 1;
        this.lastError = truncate(error);
        touch();
    }

    public void markCompensated() {
        this.status = Constants.OrderCreationSagaStatus.COMPENSATED;
        this.lastError = null;
        touch();
    }

    public boolean isRunning() {
        return Constants.OrderCreationSagaStatus.STARTED.equals(status);
    }

    public boolean isCompleted() {
        return Constants.OrderCreationSagaStatus.COMPLETED.equals(status);
    }

    public boolean isCompensating() {
        return Constants.OrderCreationSagaStatus.COMPENSATING.equals(status);
    }

    public boolean isCompensated() {
        return Constants.OrderCreationSagaStatus.COMPENSATED.equals(status);
    }

    private void touch() {
        this.updateTime = Instant.now().getEpochSecond();
    }

    private static int stepRank(String step) {
        int rank = FORWARD_STEPS.indexOf(step);
        if (rank < 0) {
            throw new IllegalArgumentException("Unknown Saga step: " + step);
        }
        return rank;
    }

    private static String truncate(String value) {
        if (value == null) {
            return null;
        }
        return value.length() <= 1000 ? value : value.substring(0, 1000);
    }
}
