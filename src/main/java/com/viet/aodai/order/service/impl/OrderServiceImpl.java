package com.viet.aodai.order.service.impl;

import com.viet.aodai.cart.domain.entity.Cart;
import com.viet.aodai.cart.repository.CartRepository;
import com.viet.aodai.core.common.exception.AuthException;
import com.viet.aodai.core.common.exception.InvalidOrderStateException;
import com.viet.aodai.core.common.exception.PaymentGatewayException;
import com.viet.aodai.core.common.exception.ResourceNotFoundException;
import com.viet.aodai.core.common.exception.UserNotFoundException;
import com.viet.aodai.order.domain.entity.Order;
import com.viet.aodai.order.domain.entity.OrderHistory;
import com.viet.aodai.order.domain.entity.OrderItem;
import com.viet.aodai.order.domain.enumeration.CancelledByType;
import com.viet.aodai.order.domain.enumeration.OrderStatus;
import com.viet.aodai.order.domain.mapper.OrderHistoryMapper;
import com.viet.aodai.order.domain.mapper.OrderItemMapper;
import com.viet.aodai.order.domain.mapper.OrderMapper;
import com.viet.aodai.order.domain.request.DirectOrderRequest;
import com.viet.aodai.order.domain.request.OrderRequest;
import com.viet.aodai.order.domain.response.OrderResponse;
import com.viet.aodai.order.repository.OrderHistoryRepository;
import com.viet.aodai.order.repository.OrderRepository;
import com.viet.aodai.order.service.OrderCreationService;
import com.viet.aodai.order.service.OrderProcessor;
import com.viet.aodai.order.service.OrderService;
import com.viet.aodai.payment.domain.entity.Payment;
import com.viet.aodai.payment.domain.enumeration.PaymentMethod;
import com.viet.aodai.payment.domain.enumeration.PaymentStatus;
import com.viet.aodai.payment.domain.mapper.PaymentMapper;
import com.viet.aodai.payment.repository.PaymentRepository;
import com.viet.aodai.payment.service.PaymentService;
import com.viet.aodai.product.domain.entity.Product;
import com.viet.aodai.user.domain.entity.User;
import com.viet.aodai.user.domain.enumeration.UserRole;
import com.viet.aodai.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.BiFunction;

@Service
@RequiredArgsConstructor
@Slf4j
public class OrderServiceImpl implements OrderService {
    private final OrderCreationService orderCreationService;
    private final OrderProcessor orderProcessor;
    private final CartRepository cartRepository;
    private final UserRepository userRepository;
    private final PaymentService paymentService;
    private final OrderRepository orderRepository;
    private final OrderHistoryRepository orderHistoryRepository;
    private final PaymentRepository paymentRepository;
    private final TransactionTemplate transactionTemplate;

    @Override
    public OrderResponse createOrderFromCart(UUID userId, OrderRequest request, String returnUrl) {
        log.info("Creating order from cart for user: {}", userId);

        return placeOrder(userId, request.getPaymentMethod(), returnUrl, (user, orderNumber) -> {
            Cart cart = cartRepository.findCartByUserId(userId)
                    .orElseThrow(() -> new AuthException("Cart not found for user: " + userId));

            if (cart.getItems().isEmpty()) {
                throw new AuthException("Cart is empty");
            }
            return orderCreationService.createOrderFromCart(user, cart, request, orderNumber);
        });
    }

    @Override
    public OrderResponse createDirectOrder(UUID userId, DirectOrderRequest request, String returnUrl) {
        return placeOrder(userId, request.getPaymentMethod(), returnUrl, (user, orderNumber) ->
                orderCreationService.createDirectOrder(user, request, orderNumber));
    }

    @Override
    public OrderResponse reOrder(UUID userId, Long sourceOrderId, String returnUrl, PaymentMethod paymentMethod) {
        return placeOrder(userId, paymentMethod, returnUrl, (user, orderNumber) ->
                orderCreationService.reOrder(user, sourceOrderId, orderNumber));
    }

    // Các bước chung của 3 cách đặt hàng, chỉ khác nhau ở createOrder
    private OrderResponse placeOrder(UUID userId, PaymentMethod paymentMethod, String returnUrl,
                                     BiFunction<User, String, Order> createOrder) {
        // Phương thức không dùng được thì báo ngay, chưa tạo đơn và trừ kho
        paymentService.requireAvailable(paymentMethod);

        Order order = transactionTemplate.execute(status -> {
            User user = validateUser(userId);
            Order newOrder = createOrder.apply(user, generateOrderNumber());

            Payment payment = orderCreationService.createPayment(newOrder, paymentMethod);
            newOrder.setPayment(payment);

            return paymentMethod.isOnline()
                    ? orderProcessor.handleRedirectPayment(newOrder, payment)
                    : orderProcessor.handleImmediatePayment(newOrder, payment);
        });

        // Đơn đã được lưu rồi mới gọi cổng thanh toán, để không khóa kho trong lúc chờ
        return buildOrderResponse(order, createPaymentUrl(order.getPayment(), returnUrl));
    }

    // Cổng thanh toán lỗi thì vẫn giữ đơn: url là null, khách gọi /api/payment/initiate để lấy link mới
    private String createPaymentUrl(Payment payment, String returnUrl) {
        try {
            return paymentService.initiatePayment(payment, returnUrl).getUrl();
        } catch (PaymentGatewayException e) {
            log.error("Cannot create payment url for payment {}", payment.getId(), e);
            return null;
        }
    }

    @Override
    @Transactional(readOnly = true)
    public Page<OrderResponse> getOrders(UUID userId, Pageable pageable) {
        return orderRepository.findByUserId(userId, pageable).map(this::buildOrderSummary);
    }

    @Override
    @Transactional(readOnly = true)
    public OrderResponse getOrder(UUID userId, Long orderId) {
        // Đơn của người khác cũng báo "not found" để không lộ sự tồn tại của đơn đó
        Order order = orderRepository.findByIdAndUserId(orderId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found"));

        // Mã QR chuyển khoản dùng lại được. Link VNPay, MoMo thì có hạn, phải lấy link mới qua /api/payment/initiate
        Payment payment = order.getPayment();
        return buildOrderResponse(order, payment.getStatus() == PaymentStatus.PENDING ? payment.getQrUrl() : null);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<OrderResponse> searchOrders(OrderStatus status, String keyword, Pageable pageable) {
        String lowerKeyword = keyword == null ? "" : keyword.trim().toLowerCase(Locale.ROOT);

        return orderRepository.searchOrders(status, lowerKeyword, pageable).map(order -> {
            OrderResponse response = buildOrderSummary(order);
            response.setCustomer(OrderMapper.toCustomerResponse(order.getUser()));
            return response;
        });
    }

    @Override
    @Transactional(readOnly = true)
    public OrderResponse getAnyOrder(Long orderId) {
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found"));

        OrderResponse response = buildOrderResponse(order, null);
        response.setCustomer(OrderMapper.toCustomerResponse(order.getUser()));
        return response;
    }

    @Override
    @Transactional
    public void confirmOrder(Long orderId,OrderStatus newOrderStatus, PaymentStatus newPaymentStatus, String note) {
        Order order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new AuthException("Order not found"));

        if (!order.getStatus().canChangeTo(newOrderStatus)) {
            throw new InvalidOrderStateException(
                    "Cannot change order from " + order.getStatus() + " to " + newOrderStatus);
        }

        Payment payment = paymentRepository.findPaymentByOrderId(orderId)
                .orElseThrow(() -> new AuthException("Payment not found"));

        if (newOrderStatus == OrderStatus.CANCELLED) {
            orderProcessor.cancelOrder(order, payment, PaymentStatus.CANCELED, CancelledByType.ADMIN, UserRole.ADMIN.name(),
                    note != null ? note : "Cancelled by admin");
            return;
        }

        // Update payment status
        if (payment.getStatus() == PaymentStatus.PENDING && newPaymentStatus != PaymentStatus.PENDING) {
            payment.setStatus(newPaymentStatus);
            payment.setPaymentDate(LocalDateTime.now());
            paymentRepository.save(payment);
        }

        if (newOrderStatus == OrderStatus.PROCESSING_FINISH) {
            orderProcessor.confirmOrderManually(orderId, note);
        } else {
            // Handle other status changes
            OrderHistory history = order.changeStatus(newOrderStatus, "ADMIN", note);
            orderHistoryRepository.save(history);
            orderRepository.save(order);
        }
        log.info("Order {} confirmed with status {} and payment status {}",
                orderId, newOrderStatus, payment.getStatus());
    }

    @Override
    @Transactional
    public void cancelOrder(UUID userId, Long orderId, String notes) {
        User user = userRepository.findUserById(userId)
                .orElseThrow(() -> new AuthException("user not found"));

        Order order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(()-> new AuthException(" Order not found"));

        if (!order.getUser().getUserId().equals(userId)) {
            throw new AuthException("You don't have permission to cancel this order");
        }

        if (order.getStatus() != OrderStatus.PENDING) {
            throw new InvalidOrderStateException(
                    "Cannot cancel order with status: " + order.getStatus() +
                            ". Only PENDING orders can be cancelled."
            );
        }

        Payment payment = paymentRepository.findPaymentByOrderId(orderId)
                .orElseThrow(() -> new AuthException("Payment not found"));

        if (payment.getStatus() == PaymentStatus.COMPLETED) {
            throw new InvalidOrderStateException(
                    "Cannot cancel order with completed payment. Please contact support."
            );
        }

        orderProcessor.cancelOrder(order, payment, PaymentStatus.CANCELED, CancelledByType.USER, user.getRole().name(),
                notes != null ? notes : "Cancelled by user");

        log.info("Order {} cancelled by user {}", orderId, userId);
    }

    private User validateUser(UUID userId){
        User user = userRepository.findUserById(userId)
                .orElseThrow(() -> new UserNotFoundException("User not found: " + userId));

        if (!user.isEnable()) {
            throw new AuthException("User account is not active");
        }

        if (!user.isAccountNonLocked()) {
            throw new AuthException("User account is locked");
        }

        return user;
    }

    private OrderResponse buildOrderSummary(Order order) {
        OrderResponse response = OrderMapper.toOrderResponse(order);
        response.setPaymentResponse(PaymentMapper.toPaymentResponse(order.getPayment()));
        return response;
    }

    private OrderResponse buildOrderResponse(Order order, String paymentUrl) {
        OrderResponse response = OrderMapper.toOrderResponse(order);

        // Set payment info
        if (order.getPayment() != null) {
            response.setPaymentResponse(PaymentMapper.toPaymentResponse(order.getPayment()));
            response.getPaymentResponse().setUrl(paymentUrl);
        }

        // Set order items
        response.setItems(order.getItems().stream()
                .sorted(Comparator.comparing(OrderItem::getId))
                .map(OrderItemMapper::toOrderItemResponse)
                .toList());

        // Set history, oldest first
        response.setHistory(order.getHistory().stream()
                .sorted(Comparator.comparing(OrderHistory::getId))
                .map(OrderHistoryMapper::toOrderHistoryResponse)
                .toList());

        return response;
    }


    private String generateOrderNumber(){
        return "ORD" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss"))
                + String.format("%04d", ThreadLocalRandom.current().nextInt(10_000));
     }

     private record OrderItemData(Product product, Integer quantity,
                                  BigDecimal unitPrice, BigDecimal totalPrice){};

}
