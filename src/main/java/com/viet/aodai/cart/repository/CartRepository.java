package com.viet.aodai.cart.repository;

import com.viet.aodai.cart.domain.entity.Cart;
import com.viet.aodai.cart.repository.impl.CartRepositoryImpl;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface CartRepository extends JpaRepository<Cart, Long>, CartRepositoryImpl {
    // FOR UPDATE: các thao tác trên cùng một giỏ chạy lần lượt. Bấm đặt hàng 2 lần cùng lúc
    // thì lần sau phải chờ và thấy giỏ đã trống
    @Query(value = """
            SELECT * FROM carts c
            WHERE c.user_id = :userId
            FOR UPDATE
            """,
    nativeQuery = true)
    Optional<Cart> findCartByUserId(@Param("userId") UUID userId);

    // Chỉ để xem: không khóa, lấy sẵn sản phẩm và tồn kho trong một câu truy vấn
    @Query("""
            select c from Cart c
            left join fetch c.items i
            left join fetch i.product p
            left join fetch p.inventory
            where c.user.userId = :userId
            """)
    Optional<Cart> findWithItemsByUserId(@Param("userId") UUID userId);

    // Hai request đầu tiên cùng lúc vẫn chỉ tạo một giỏ
    @Modifying
    @Query(value = """
            INSERT INTO carts(user_id, created_at, updated_at)
            VALUES (:userId, NOW(), NOW())
            ON CONFLICT DO NOTHING
            """,
    nativeQuery = true)
    void createIfAbsent(@Param("userId") UUID userId);
}
