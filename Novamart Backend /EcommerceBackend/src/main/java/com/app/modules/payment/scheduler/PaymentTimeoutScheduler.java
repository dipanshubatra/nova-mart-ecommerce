package com.app.modules.payment.scheduler;

import com.app.modules.payment.service.PaymentService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class PaymentTimeoutScheduler {

    private static final Logger log = LoggerFactory.getLogger(PaymentTimeoutScheduler.class);

    private final PaymentService paymentService;

    public PaymentTimeoutScheduler(PaymentService paymentService) {
        this.paymentService = paymentService;
    }

    /**
     * Runs every 5 minutes.
     * Finds all PAYMENT_PENDING orders older than 30 minutes
     * and expires them — releasing reserved stock.
     */
    @Scheduled(fixedDelay = 5 * 60 * 1000) // every 5 minutes
    public void expireTimedOutPayments() {
        log.debug("Running payment timeout scheduler");
        try {
            paymentService.expireTimedOutOrders();
        } catch (Exception e) {
            log.error("Payment timeout scheduler error: {}", e.getMessage(), e);
        }
    }
}