package com.github.chenzm77.payment.trigger.job;

import com.github.chenzm77.payment.app.service.PaymentReconciliationService;
import com.github.chenzm77.payment.app.service.PaymentRefundApplicationService;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class PaymentRecoveryJob {
    private final PaymentReconciliationService payments;
    private final PaymentRefundApplicationService refunds;

    @Scheduled(fixedDelayString = "${payment.recovery.scan-delay-ms:5000}")
    public void reconcilePayments() {
        payments.scanDuePayments();
    }

    @Scheduled(fixedDelayString = "${payment.recovery.scan-delay-ms:5000}")
    public void reconcileRefunds() {
        refunds.scanDueRefunds();
    }
}
