package com.github.chenzm77.order.app.process.model;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class OrderCreationProcessStateTest {

    @Test
    void decisionDeadlineAndLeaseAreIndependentGuards() {
        OrderCreationProcessState state = OrderCreationProcessState.builder()
                .status(OrderCreationProcessState.TRYING)
                .leaseUntil(120L)
                .decisionDeadline(110L)
                .build();

        assertTrue(state.hasValidLease(115L));
        assertTrue(state.isDecisionExpired(115L));
        assertFalse(state.canBeRecovered(115L));
        assertTrue(state.canBeRecovered(121L));
    }

    @Test
    void terminalStatesCannotBeRecovered() {
        OrderCreationProcessState committed = OrderCreationProcessState.builder()
                .status(OrderCreationProcessState.COMMITTED)
                .leaseUntil(1L).decisionDeadline(1L).build();
        assertFalse(committed.canBeRecovered(100L));
    }
}
