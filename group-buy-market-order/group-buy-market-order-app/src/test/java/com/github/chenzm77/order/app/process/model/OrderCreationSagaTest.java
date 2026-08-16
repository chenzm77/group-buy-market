package com.github.chenzm77.order.app.process.model;

import com.github.chenzm77.order.types.common.Constants;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OrderCreationSagaTest {

    @Test
    void compensationDoesNotEraseForwardCheckpoint() {
        OrderCreationSaga saga = OrderCreationSaga.start(
                "request-1", 7L, Constants.OrderType.NORMAL, 9L, "fingerprint");
        saga.completeForwardStep(Constants.OrderCreationStep.INVENTORY_RESERVED);

        saga.beginCompensation("downstream failed");

        assertEquals(Constants.OrderCreationStep.INVENTORY_RESERVED, saga.getLastCompletedStep());
        assertEquals(Constants.OrderCreationSagaStatus.COMPENSATING, saga.getStatus());
        assertTrue(saga.hasCompleted(Constants.OrderCreationStep.COUPON_RESERVED));
        assertFalse(saga.hasCompleted(Constants.OrderCreationStep.ORDER_CREATED));
    }

    @Test
    void startsWithValidPersistenceDefaults() {
        OrderCreationSaga saga = OrderCreationSaga.start(
                "request-2", 8L, Constants.OrderType.GROUP_BUY, null, "fingerprint");

        assertEquals(Long.valueOf(0L), saga.getVersion());
        assertEquals(Integer.valueOf(0), saga.getRetryCount());
        assertEquals(Constants.OrderCreationStep.STARTED, saga.getLastCompletedStep());
        assertTrue(saga.isRunning());
    }
}
