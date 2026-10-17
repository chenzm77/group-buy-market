package com.github.chenzm77.payment.trigger.logging;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.payment.domain.acl.PayChannelProvider;
import com.github.chenzm77.payment.domain.payment.model.PayNotifyResult;
import com.github.chenzm77.payment.domain.payment.model.aggregate.PaymentOrder;
import com.github.chenzm77.payment.domain.payment.repository.PaymentOrderRepository;
import com.github.chenzm77.payment.domain.service.impl.PaymentDomainServiceImpl;
import com.github.chenzm77.payment.types.common.Constants;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class PaymentLoggingTest {
    private static final String PRIVATE_PAYLOAD = "private-payment-signature-and-channel-payload";
    private final PaymentOrderRepository repository = mock(PaymentOrderRepository.class);
    private final PayChannelProvider channel = mock(PayChannelProvider.class);
    private final PaymentDomainServiceImpl service = new PaymentDomainServiceImpl();
    private final Logger logger = (Logger) LoggerFactory.getLogger(PaymentDomainServiceImpl.class);
    private final ListAppender<ILoggingEvent> events = new ListAppender<>();
    private Level previousLevel;
    private boolean previousAdditive;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "paymentOrderRepository", repository);
        ReflectionTestUtils.setField(service, "payChannelProvider", channel);
        previousLevel = logger.getLevel();
        previousAdditive = logger.isAdditive();
        logger.setLevel(Level.DEBUG);
        logger.setAdditive(false);
        events.start();
        logger.addAppender(events);
    }

    @AfterEach
    void close() {
        logger.detachAppender(events);
        logger.setLevel(previousLevel);
        logger.setAdditive(previousAdditive);
        events.stop();
    }

    @Test
    void validCallbackStillChangesStateAndLogsOnlySafeIdentifiers() {
        PaymentOrder payment = payment(Constants.PaymentStatus.PAYING);
        verifiedCallback(true);
        when(repository.findByPaymentNo("payment-no")).thenReturn(payment);
        when(repository.casUpdateStatus(201L, Constants.PaymentStatus.PAYING,
                Constants.PaymentStatus.SUCCESS)).thenReturn(1);

        PayNotifyResult result = service.handleAlipayNotify(Map.of("sign", PRIVATE_PAYLOAD));

        assertThat(result.isStatusChanged()).isTrue();
        assertThat(result.getPaymentOrder().getStatus()).isEqualTo(Constants.PaymentStatus.SUCCESS);
        verify(repository).update(payment);
        assertEvent(Level.INFO, "event=payment.succeeded.staged orderId=101 paymentId=201");
        assertSafeLogs();
    }

    @Test
    void duplicateCallbackIsDebugOnlyAndDoesNotUpdateAgain() {
        verifiedCallback(true);
        when(repository.findByPaymentNo("payment-no")).thenReturn(payment(Constants.PaymentStatus.SUCCESS));

        assertThat(service.handleAlipayNotify(Map.of("sign", PRIVATE_PAYLOAD)).isStatusChanged()).isFalse();

        assertEvent(Level.DEBUG, "event=payment.callback.reused orderId=101 paymentId=201");
        verify(repository, never()).update(any());
        verify(repository, never()).casUpdateStatus(any(), any(), any());
        assertSafeLogs();
    }

    @Test
    void invalidSignatureWarnsAndStillRejectsWithoutTouchingDatabase() {
        verifiedCallback(false);

        assertThatThrownBy(() -> service.handleAlipayNotify(Map.of("sign", PRIVATE_PAYLOAD)))
                .isInstanceOf(AppException.class);

        assertEvent(Level.WARN, "event=payment.callback.rejected reason=signature_verification_failed");
        verifyNoInteractions(repository);
        assertSafeLogs();
    }

    private void verifiedCallback(boolean valid) {
        when(channel.verifyNotify(any())).thenReturn(new PayChannelProvider.NotifyVerifyResult(valid,
                "payment-no", "channel-order", Constants.TradeStatus.TRADE_SUCCESS, "500.00", PRIVATE_PAYLOAD));
    }

    private PaymentOrder payment(String status) {
        return PaymentOrder.builder().id(201L).orderId(101L).paymentNo("payment-no")
                .amount(50000L).status(status).payForm(PRIVATE_PAYLOAD).payUrl(PRIVATE_PAYLOAD)
                .channelResponse(PRIVATE_PAYLOAD).build();
    }

    private void assertEvent(Level level, String message) {
        assertThat(events.list).anyMatch(event -> event.getLevel() == level
                && event.getFormattedMessage().equals(message));
    }

    private void assertSafeLogs() {
        assertThat(events.list).allMatch(event -> !event.getFormattedMessage().contains(PRIVATE_PAYLOAD));
    }
}
