package com.github.chenzm77.payment.trigger.logging;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.payment.api.dto.AlipayNotifyCommandDTO;
import com.github.chenzm77.payment.app.acl.OrderProvider;
import com.github.chenzm77.payment.app.acl.PayChannelProvider;
import com.github.chenzm77.payment.app.port.IntegrationMessagePublisher;
import com.github.chenzm77.payment.app.service.PaymentApplicationService;
import com.github.chenzm77.payment.app.service.PaymentTransactions;
import com.github.chenzm77.payment.types.enums.ResponseCode;
import com.github.chenzm77.payment.domain.payment.model.aggregate.PaymentOrder;
import com.github.chenzm77.payment.domain.payment.repository.PaymentOrderRepository;
import com.github.chenzm77.payment.types.common.Constants;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class PaymentLoggingTest {
    private static final String PRIVATE_PAYLOAD = "private-payment-signature-and-channel-payload";
    private final PaymentOrderRepository repository = mock(PaymentOrderRepository.class);
    private final PayChannelProvider channel = mock(PayChannelProvider.class);
    private final PaymentApplicationService service = new PaymentApplicationService(mock(OrderProvider.class), channel,
            repository, new PaymentTransactions(repository, mock(IntegrationMessagePublisher.class)));
    private final Logger logger = (Logger) LoggerFactory.getLogger("com.github.chenzm77.payment.app.service");
    private final ListAppender<ILoggingEvent> events = new ListAppender<>();
    private Level previousLevel;
    private boolean previousAdditive;

    @BeforeEach
    void setUp() {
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
        when(repository.lockByOrderId(101L)).thenReturn(payment);
        when(repository.updateState(payment, Constants.PaymentStatus.PAYING)).thenReturn(true);

        assertThat(service.handleAlipayNotify(notifyRequest())).isEqualTo("success");

        assertThat(payment.getStatus()).isEqualTo(Constants.PaymentStatus.SUCCESS);
        verify(repository).updateState(payment, Constants.PaymentStatus.PAYING);
        assertEvent(Level.INFO, "event=payment.succeeded.staged orderId=101 paymentId=201");
        assertSafeLogs();
    }

    @Test
    void duplicateCallbackIsDebugOnlyAndDoesNotUpdateAgain() {
        verifiedCallback(true);
        PaymentOrder payment = payment(Constants.PaymentStatus.SUCCESS);
        payment.setPaidAt(1786000000000L);
        when(repository.findByPaymentNo("payment-no")).thenReturn(payment);
        when(repository.lockByOrderId(101L)).thenReturn(payment);

        assertThat(service.handleAlipayNotify(notifyRequest())).isEqualTo("success");

        assertEvent(Level.DEBUG, "event=payment.callback.reused orderId=101 paymentId=201");
        verify(repository, never()).updateState(any(), any());
        assertSafeLogs();
    }

    @Test
    void invalidSignatureWarnsAndStillRejectsWithoutTouchingDatabase() {
        verifiedCallback(false);

        assertThatThrownBy(() -> service.handleAlipayNotify(notifyRequest()))
                .isInstanceOf(AppException.class);

        assertEvent(Level.WARN, "event=payment.callback.rejected reason=signature_verification_failed");
        verifyNoInteractions(repository);
        assertSafeLogs();
    }

    private void verifiedCallback(boolean valid) {
        if (valid) {
            when(channel.verifyNotify(any())).thenReturn(new PayChannelProvider.TradeResult(PayChannelProvider.TradeStatus.PAID,
                    "payment-no", "channel-order", 50_000L, 1786000000000L, PRIVATE_PAYLOAD));
        } else {
            var code = ResponseCode.ALIPAY_VERIFY_FAILED;
            when(channel.verifyNotify(any())).thenThrow(new AppException(code.getCode(), code.getInfo(), code.getCategory()));
        }
    }

    private AlipayNotifyCommandDTO notifyRequest() {
        return AlipayNotifyCommandDTO.builder().params(Map.of("sign", PRIVATE_PAYLOAD)).build();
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
