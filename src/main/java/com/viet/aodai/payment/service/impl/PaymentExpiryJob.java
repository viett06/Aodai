package com.viet.aodai.payment.service.impl;

import com.viet.aodai.payment.repository.PaymentRepository;
import com.viet.aodai.payment.service.PaymentService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.concurrent.TimeUnit;

/** Khách bỏ dở thanh toán online thì hủy đơn và trả hàng về kho. */
@Slf4j
@Component
@RequiredArgsConstructor
public class PaymentExpiryJob {
    // Chờ thêm sau khi link hết hạn: kết quả có thể về trễ, VNPay gửi lại cách nhau 5 phút
    private static final int GRACE_MINUTES = 10;

    private final PaymentRepository paymentRepository;
    private final PaymentService paymentService;

    @Value("${payment.expire-minutes}")
    private int expireMinutes;

    @Scheduled(initialDelay = 1, fixedDelay = 1, timeUnit = TimeUnit.MINUTES)
    public void cancelUnpaidOrders() {
        LocalDateTime createdBefore = LocalDateTime.now().minusMinutes(expireMinutes + GRACE_MINUTES);
        for (Long paymentId : paymentRepository.findUnpaidOnlinePaymentIds(createdBefore)) {
            try {
                paymentService.expirePayment(paymentId);
            } catch (RuntimeException e) {
                log.error("Cannot expire payment {}", paymentId, e); // đơn khác vẫn được xử lý
            }
        }
    }
}
