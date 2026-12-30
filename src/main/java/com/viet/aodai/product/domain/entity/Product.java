package com.viet.aodai.product.domain.entity;

import com.viet.aodai.cart.domain.entity.CartItem;
import com.viet.aodai.order.domain.entity.OrderItem;
import jakarta.persistence.*;
import jakarta.validation.constraints.Positive;
import lombok.*;

import org.hibernate.annotations.ColumnDefault;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.Set;

@Entity
@Table(name = "products")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Product {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false, length = 100)
    private String name;
    @Column(columnDefinition = "TEXT")
    private String description;
    @Column(nullable = false, length = 100)
    private String brand;
    @Column(nullable = false)
    private String image;
    @Column(nullable = false, precision = 10, scale = 2)
    @Positive
    private BigDecimal price;

    // Đã xóa: ẩn khỏi cửa hàng và không bán được nữa, đơn cũ vẫn giữ
    @Column(nullable = false)
    @ColumnDefault("false")
    private boolean deleted;

    @Column(name = "created_at")
    private LocalDateTime createdAt;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @OneToMany(
            mappedBy = "product",
            cascade = CascadeType.ALL,
            orphanRemoval = true
    )
    private Set<CartItem> cartItems = new HashSet<>();

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "category_id", nullable = false)
    private Category category;

    @OneToMany(mappedBy = "product")
    private Set<OrderItem> orderItems;

    @OneToOne(mappedBy = "product")
    private Inventory inventory;

    @PrePersist
    protected void onCreate() {
        createdAt = LocalDateTime.now();
        updatedAt = LocalDateTime.now();
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = LocalDateTime.now();
    }

    // Số lượng còn bán được. Sản phẩm thêm thẳng vào database có thể chưa có dòng inventory
    public int getAvailableQuantity() {
        return deleted || inventory == null ? 0 : inventory.getQuantity();
    }

}
