package com.viet.aodai.shipment.domain.entity;

import com.viet.aodai.order.domain.entity.Order;
import com.viet.aodai.order.domain.enumeration.OrderStatus;
import com.viet.aodai.shipment.domain.enumeration.ShipmentStatus;
import com.viet.aodai.shipment.domain.enumeration.ShippingMethod;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "shipments")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Shipment {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "order_id", nullable = false)
    private Order order;

    @Enumerated(EnumType.STRING)
    @Column(name = "shipping_method", nullable = false, length = 100)
    private ShippingMethod shippingMethod;

    // Hãng vận chuyển và mã vận đơn của hãng, admin nhập khi gửi hàng
    @Column(length = 100)
    private String carrier;

    @Column(name = "tracking_number", length = 50)
    private String trackingNumber;

    @Enumerated(EnumType.STRING)
    private ShipmentStatus status;

    @Column(name = "estimated_delivery")
    private LocalDate estimatedDelivery;

    @Column(name = "actual_delivery")
    private LocalDate actualDelivery;

    // null ở đơn đặt trước khi có hai cột này
    @Column(name = "recipient_name", length = 100)
    private String recipientName;

    @Column(name = "recipient_phone", length = 20)
    private String recipientPhone;

    @Column(name = "shipping_address", columnDefinition = "TEXT", nullable = false)
    private String shippingAddress;

    @Column(name = "shipping_cost", nullable = false)
    private BigDecimal shippingCost;

    @Column(name = "created_at")
    private LocalDateTime createdAt;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        createdAt = LocalDateTime.now();
        updatedAt = LocalDateTime.now();
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = LocalDateTime.now();
    }

    // Trạng thái giao hàng luôn đi theo đơn, không sửa riêng, nên hai bên không lệch nhau
    public void followOrder(OrderStatus orderStatus) {
        status = switch (orderStatus) {
            case PENDING -> ShipmentStatus.PENDING;
            case PROCESSING_FINISH -> ShipmentStatus.PROCESSING;
            case SHIPPED -> ShipmentStatus.IN_TRANSIT;
            case DELIVERED -> ShipmentStatus.DELIVERED;
            case CANCELLED, FAIL -> ShipmentStatus.CANCELLED;
        };
        // Đơn đã giao vẫn có thể ghi thêm lịch sử (khách trả tiền sau), giữ ngày giao lần đầu
        if (status == ShipmentStatus.DELIVERED && actualDelivery == null) {
            actualDelivery = LocalDate.now();
        }
    }
}
