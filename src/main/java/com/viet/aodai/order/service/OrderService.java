package com.viet.aodai.order.service;

import com.viet.aodai.order.domain.entity.Order;
import com.viet.aodai.order.domain.enumeration.OrderStatus;
import com.viet.aodai.order.domain.request.DirectOrderRequest;
import com.viet.aodai.order.domain.request.OrderRequest;
import com.viet.aodai.order.domain.response.OrderResponse;
import com.viet.aodai.payment.domain.enumeration.PaymentMethod;
import com.viet.aodai.payment.domain.enumeration.PaymentStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.Map;
import java.util.UUID;

public interface OrderService {
    OrderResponse createOrderFromCart(UUID userId, OrderRequest request, String returnUrl);
    OrderResponse createDirectOrder(UUID userId, DirectOrderRequest request, String returnUrl);
    OrderResponse reOrder(UUID userId, Long sourceOrderId, String returnUrl, PaymentMethod paymentMethod);
    // Đơn của chính khách này, mới nhất trước. Không kèm sản phẩm và lịch sử
    Page<OrderResponse> getOrders(UUID userId, Pageable pageable);

    OrderResponse getOrder(UUID userId, Long orderId);

    // Dành cho admin: đơn của mọi khách, kèm thông tin người đặt. status và keyword có thể là null
    Page<OrderResponse> searchOrders(OrderStatus status, String keyword, Pageable pageable);

    OrderResponse getAnyOrder(Long orderId);

    void confirmOrder(Long orderId, OrderStatus orderStatus, PaymentStatus paymentStatus, String note);

    void cancelOrder(UUID userId, Long orderId, String notes);
}
