package com.viet.aodai.payment.service;

import com.viet.aodai.payment.domain.entity.Payment;
import com.viet.aodai.payment.domain.enumeration.PaymentMethod;
import com.viet.aodai.payment.domain.enumeration.WebhookResult;
import com.viet.aodai.payment.domain.request.PaymentInitiateRequest;
import com.viet.aodai.payment.domain.response.PaymentInitiateResponse;

import java.net.URI;
import java.util.Map;
import java.util.UUID;

public interface PaymentService {
    // Báo lỗi nếu phương thức chưa hỗ trợ hoặc chưa cấu hình
    void requireAvailable(PaymentMethod method);

    PaymentInitiateResponse initiatePayment(Payment payment, String returnUrl);

    // Khách xin link thanh toán mới cho đơn của mình
    PaymentInitiateResponse initiatePayment(UUID userId, PaymentInitiateRequest request);

    WebhookResult handleWebhook(PaymentMethod method, Map<String, String> params);

    // Trang frontend sẽ mở sau khi khách thanh toán xong
    URI getReturnPage(PaymentMethod method, Map<String, String> params);

    void confirmPaymentManually(Long paymentId); // admin xác nhận đã nhận tiền COD hoặc chuyển khoản

    void expirePayment(Long paymentId);
}
