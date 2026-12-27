package com.viet.aodai.order.service;

import com.viet.aodai.order.domain.entity.Order;
import com.viet.aodai.order.domain.enumeration.CancelledByType;
import com.viet.aodai.payment.domain.entity.Payment;
import com.viet.aodai.payment.domain.enumeration.PaymentStatus;

public interface OrderProcessor {
    // transactionId là mã giao dịch của cổng thanh toán, null nếu admin xác nhận tay
    Order processPaymentResult(Payment payment, PaymentStatus paymentStatus, String transactionId);

    Order handleImmediatePayment(Order order, Payment payment);

    Order handleRedirectPayment(Order order, Payment payment);

    void confirmOrderManually(Long orderId, String notes);

    // Đổi trạng thái đơn, đóng payment đang chờ và trả hàng về kho
    void cancelOrder(Order order, Payment payment, PaymentStatus paymentStatus,
                     CancelledByType cancelledBy, String changedBy, String reason);
}
