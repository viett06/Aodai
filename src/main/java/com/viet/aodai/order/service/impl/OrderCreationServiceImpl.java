package com.viet.aodai.order.service.impl;

import com.viet.aodai.cart.domain.entity.Cart;
import com.viet.aodai.cart.domain.entity.CartItem;
import com.viet.aodai.cart.repository.CartRepository;
import com.viet.aodai.core.common.exception.AuthException;
import com.viet.aodai.core.common.exception.InsufficientStockException;
import com.viet.aodai.order.domain.entity.Order;
import com.viet.aodai.order.domain.entity.OrderItem;
import com.viet.aodai.order.domain.enumeration.OrderStatus;
import com.viet.aodai.order.domain.enumeration.OrderType;
import com.viet.aodai.order.domain.request.DirectOrderRequest;
import com.viet.aodai.order.domain.request.OrderRequest;
import com.viet.aodai.order.repository.OrderRepository;
import com.viet.aodai.order.service.OrderCreationService;
import com.viet.aodai.payment.domain.entity.Payment;
import com.viet.aodai.payment.domain.enumeration.PaymentMethod;
import com.viet.aodai.payment.domain.enumeration.PaymentStatus;
import com.viet.aodai.payment.repository.PaymentRepository;
import com.viet.aodai.product.domain.entity.Product;
import com.viet.aodai.product.repository.InventoryRepository;
import com.viet.aodai.product.repository.ProductRepository;
import com.viet.aodai.shipment.domain.entity.Shipment;
import com.viet.aodai.shipment.service.ShipmentService;
import com.viet.aodai.user.domain.entity.User;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;

@Service
@RequiredArgsConstructor
@Slf4j
public class OrderCreationServiceImpl implements OrderCreationService {
    private final ProductRepository productRepository;
    private final OrderRepository orderRepository;
    private final PaymentRepository paymentRepository;
    private final CartRepository cartRepository;
    private final InventoryRepository inventoryRepository;
    private final ShipmentService shipmentService;

    @Override
    @Transactional
    public Order createOrderFromCart(User user, Cart cart, OrderRequest request, String orderNumber) {
        Order order = newOrder(user, OrderType.FROM_CART, orderNumber,
                request.getShippingAddress(), request.getBillingAddress(), request.getNotes());
        order.setSourceCartId(cart.getId());

        // Luôn trừ kho theo thứ tự product id để hai đơn cùng lúc không khóa chéo nhau (deadlock)
        List<CartItem> cartItems = cart.getItems().stream()
                .sorted(Comparator.comparing((CartItem item) -> item.getProduct().getId()))
                .toList();
        for (CartItem cartItem : cartItems) {
            addItem(order, cartItem.getProduct(), cartItem.getQuantity());
        }
        shipmentService.addShipment(order, request.getShippingMethod(),
                request.getRecipientName(), request.getRecipientPhone());

        Order savedOrder = orderRepository.save(order);
        clearCart(cart);
        return savedOrder;
    }

    @Override
    @Transactional
    public Order createDirectOrder(User user, DirectOrderRequest request, String orderNumber) {
        Product product = productRepository.findById(request.getProductId())
                .orElseThrow(() -> new AuthException("Product not found"));

        Order order = newOrder(user, OrderType.BUY_NOW, orderNumber,
                request.getShippingAddress(), request.getBillingAddress(), request.getNotes());
        addItem(order, product, request.getQuantity());
        shipmentService.addShipment(order, request.getShippingMethod(),
                request.getRecipientName(), request.getRecipientPhone());

        return orderRepository.save(order);
    }

    @Override
    @Transactional
    public Order reOrder(User user, Long sourceOrderId, String orderNumber) {
        // Đơn của người khác cũng báo "not found" để không lộ địa chỉ và sự tồn tại của đơn đó
        Order sourceOrder = orderRepository.findById(sourceOrderId)
                .filter(source -> source.getUser().getUserId().equals(user.getUserId()))
                .orElseThrow(() -> new AuthException("Order not found"));

        Order order = newOrder(user, OrderType.REORDER, orderNumber,
                sourceOrder.getShippingAddress(), sourceOrder.getBillingAddress(), sourceOrder.getNotes());
        order.setSourceOrderId(sourceOrderId); // Link đến order gốc

        List<OrderItem> sourceItems = sourceOrder.getItems().stream()
                .sorted(Comparator.comparing((OrderItem item) -> item.getProduct().getId()))
                .toList();
        for (OrderItem sourceItem : sourceItems) {
            addItem(order, sourceItem.getProduct(), sourceItem.getQuantity());
        }
        // Giao như đơn cũ nhưng tính theo bảng phí hiện tại
        Shipment source = sourceOrder.getShipment();
        shipmentService.addShipment(order, source.getShippingMethod(),
                source.getRecipientName(), source.getRecipientPhone());

        return orderRepository.save(order);
    }

    private Order newOrder(User user, OrderType type, String orderNumber,
                           String shippingAddress, String billingAddress, String notes) {
        return Order.builder()
                .orderNumber(orderNumber)
                .user(user)
                .orderType(type)
                .status(OrderStatus.PENDING)
                .totalAmount(BigDecimal.ZERO) // cộng dần trong addItem và addShipment
                .shippingAddress(shippingAddress)
                .billingAddress(billingAddress)
                .notes(notes)
                .items(new HashSet<>())
                .history(new HashSet<>())
                .build();
    }

    // Trừ kho rồi thêm sản phẩm vào đơn theo giá hiện tại. Item được lưu cùng order nhờ cascade.
    private void addItem(Order order, Product product, int quantity) {
        takeStock(product, quantity);

        BigDecimal itemTotal = product.getPrice().multiply(BigDecimal.valueOf(quantity));
        order.getItems().add(OrderItem.builder()
                .order(order)
                .product(product)
                .productName(product.getName())
                .quantity(quantity)
                .unitPrice(product.getPrice())
                .totalPrice(itemTotal)
                .build());
        order.setTotalAmount(order.getTotalAmount().add(itemTotal));
    }

    private void takeStock(Product product, int quantity) {
        if (inventoryRepository.decreaseStock(product.getId(), quantity) == 1) {
            return;
        }
        Integer available = inventoryRepository.findQuantityByProduct(product.getId())
                .orElseThrow(() -> new AuthException("Inventory not found for product: " + product.getId()));
        throw new InsufficientStockException(
                "Insufficient stock for product: " + product.getName(),
                product.getId(),
                available,
                quantity
        );
    }

    private void clearCart(Cart cart){
        cart.getItems().clear();
        cart.setUpdatedAt(LocalDateTime.now());
        cartRepository.save(cart);
    }

    @Override
    @Transactional
    public Payment createPayment(Order order, PaymentMethod paymentMethod) {
        Payment payment = Payment.builder()
                .order(order)
                .paymentMethod(paymentMethod)
                .amount(order.getTotalAmount().setScale(0, RoundingMode.HALF_UP)) // tiền Việt không có số lẻ
                .noteContent(order.getOrderNumber()) // cũng là nội dung chuyển khoản
                .status(PaymentStatus.PENDING)
                .build();
        return paymentRepository.save(payment);
    }
}
