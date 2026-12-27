package com.viet.aodai.payment.service;

import com.viet.aodai.payment.domain.entity.Payment;
import com.viet.aodai.payment.domain.enumeration.PaymentMethod;
import com.viet.aodai.payment.domain.response.CallBackResult;

import java.time.LocalDateTime;
import java.util.Map;

public interface PaymentGatewayHandler {
    PaymentMethod supportedMethod();

    // Báo lỗi nếu chưa cấu hình key. Được gọi trước khi tạo đơn và trừ kho
    default void requireConfigured() {
    }

    /**
     * Trả về link thanh toán (hoặc link ảnh QR), null nếu không cần.
     * @param reference mã của lần thanh toán này, mỗi lần một mã khác nhau
     */
    String initiate(Payment payment, String reference, String returnUrl, LocalDateTime expiresAt);

    // Kiểm tra chữ ký và đọc kết quả cổng gửi về
    default CallBackResult processWebhook(Map<String, String> params) {
        throw new UnsupportedOperationException(supportedMethod() + " has no webhook");
    }
}
