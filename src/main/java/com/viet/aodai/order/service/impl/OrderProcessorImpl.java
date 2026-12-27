package com.viet.aodai.order.service.impl;

import com.viet.aodai.order.domain.entity.Order;
import com.viet.aodai.order.domain.entity.OrderHistory;
import com.viet.aodai.order.domain.entity.OrderItem;
import com.viet.aodai.order.domain.enumeration.CancelledByType;
import com.viet.aodai.order.domain.enumeration.OrderStatus;
import com.viet.aodai.order.repository.OrderHistoryRepository;
import com.viet.aodai.order.repository.OrderRepository;
import com.viet.aodai.order.service.OrderProcessor;
import com.viet.aodai.payment.domain.entity.Payment;
import com.viet.aodai.payment.domain.enumeration.PaymentStatus;
import com.viet.aodai.payment.repository.PaymentRepository;
import com.viet.aodai.product.repository.InventoryRepository;
import com.viet.aodai.user.domain.enumeration.UserRole;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.Comparator;

@Service
@RequiredArgsConstructor
@Slf4j
public class OrderProcessorImpl implements OrderProcessor {
    private final OrderRepository orderRepository;
    private final OrderHistoryRepository orderHistoryRepository;
    private final PaymentRepository paymentRepository;
    private final InventoryRepository inventoryRepository;

    @Override
    @Transactional
    public Order processPaymentResult(Payment payment, PaymentStatus paymentStatus, String transactionId) {
        Order order = payment.getOrder();

        if (paymentStatus == PaymentStatus.COMPLETED){
            return handlePaymentSuccess(order, payment, transactionId);
        }else if (paymentStatus == PaymentStatus.FAILED){
            return handlePaymentFailure(order, payment);
        }

        return order;
    }

    @Override
    @Transactional
    public Order handleImmediatePayment(Order order, Payment payment) {
        OrderHistory history = order.changeStatus(
                OrderStatus.PENDING,
                UserRole.CUSTOMER.name(),
                "Order created with " + payment.getPaymentMethod()
        );
        orderHistoryRepository.save(history);
        order.getHistory().add(history);

        return orderRepository.save(order);
    }

    @Override
    @Transactional
    public Order handleRedirectPayment(Order order, Payment payment) {
        OrderHistory history = order.changeStatus(
                OrderStatus.PENDING,
                UserRole.CUSTOMER.name(),
                "Waiting for payment confirmation"
        );

        orderHistoryRepository.save(history);
        order.getHistory().add(history);

        return orderRepository.save(order);
    }

    @Override
    @Transactional
    public void confirmOrderManually(Long orderId, String notes) {
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new IllegalArgumentException("Order not found"));

        OrderStatus oldStatus = order.getStatus();

        order.setStatus(OrderStatus.PROCESSING_FINISH);

        OrderHistory history = OrderHistory.builder()
                .order(order)
                .oldStatus(oldStatus)
                .newStatus(OrderStatus.PROCESSING_FINISH)
                .changedBy(UserRole.ADMIN.name())
                .notes(notes != null ? notes : "Manually confirmed by admin")
                .build();

        orderHistoryRepository.save(history);
        order.getHistory().add(history);

        orderRepository.save(order);
        log.info("Order {} manually confirmed by admin", orderId);

    }

    @Override
    @Transactional
    public void cancelOrder(Order order, Payment payment, PaymentStatus paymentStatus,
                            CancelledByType cancelledBy, String changedBy, String reason) {
        OrderHistory history = order.changeStatus(OrderStatus.CANCELLED, changedBy, reason);
        orderHistoryRepository.save(history);

        order.setCancelledBy(cancelledBy);
        order.setCancelReason(reason);
        order.setCancelDate(LocalDateTime.now());
        orderRepository.save(order);

        if (payment.getStatus() == PaymentStatus.PENDING) {
            payment.setStatus(paymentStatus);
            paymentRepository.save(payment);
        }

        order.getItems().stream()
                .sorted(Comparator.comparing((OrderItem item) -> item.getProduct().getId()))
                .forEach(item -> inventoryRepository.increaseStock(item.getProduct().getId(), item.getQuantity()));
    }

    private Order handlePaymentSuccess(Order order, Payment payment, String transactionId){
        // Khách trả thêm lần nữa bằng link cũ. Giữ giao dịch đầu, ghi lại giao dịch này để hoàn tiền
        if (payment.getStatus() == PaymentStatus.COMPLETED && payment.getTransactionId() != null) {
            log.error("Order {} was paid twice, transaction {} needs a refund", order.getOrderNumber(), transactionId);
            return addHistory(order, order.getStatus(),
                    "Paid twice, refund needed for transaction " + transactionId);
        }

        payment.setStatus(PaymentStatus.COMPLETED);
        payment.setTransactionId(transactionId);
        payment.setPaymentDate(LocalDateTime.now());
        paymentRepository.save(payment);

        // Tiền về sau khi đơn đã hủy: hàng đã trả về kho và có thể đã bán, nên không mở lại đơn
        if (order.getStatus() == OrderStatus.CANCELLED) {
            log.error("Order {} was paid after being cancelled, transaction {} needs a refund",
                    order.getOrderNumber(), transactionId);
            return addHistory(order, OrderStatus.CANCELLED,
                    "Paid after the order was cancelled, refund needed for transaction " + transactionId);
        }

        log.info("Payment completed for order: {}, payment: {}",
                order.getOrderNumber(), payment.getId());

        // Admin có thể đã xác nhận hoặc giao đơn trước khi tiền về
        OrderStatus newStatus = order.getStatus() == OrderStatus.PENDING
                ? OrderStatus.PROCESSING_FINISH
                : order.getStatus();
        return addHistory(order, newStatus, "Payment completed via " + payment.getPaymentMethod());
    }

    private Order handlePaymentFailure(Order order, Payment payment){
        log.warn("Payment failed for order: {}, payment: {}",
                order.getOrderNumber(), payment.getId());

        if (order.getStatus() == OrderStatus.PENDING) {
            cancelOrder(order, payment, PaymentStatus.FAILED, CancelledByType.SYSTEM, UserRole.SYSTEM.name(),
                    "Payment failed via " + payment.getPaymentMethod());
            return order;
        }
        payment.setStatus(PaymentStatus.FAILED);
        paymentRepository.save(payment);
        return order;
    }

    private Order addHistory(Order order, OrderStatus newStatus, String notes) {
        orderHistoryRepository.save(order.changeStatus(newStatus, UserRole.SYSTEM.name(), notes));
        return orderRepository.save(order);
    }
}
