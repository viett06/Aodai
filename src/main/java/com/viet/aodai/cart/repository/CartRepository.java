package com.viet.aodai.cart.repository;

import com.viet.aodai.cart.domain.entity.Cart;
import com.viet.aodai.cart.repository.impl.CartRepositoryImpl;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface CartRepository extends JpaRepository<Cart, Long>, CartRepositoryImpl {
    // FOR UPDATE: bấm đặt hàng 2 lần cùng lúc thì lần sau phải chờ và thấy giỏ đã trống
    @Query(value = """
            SELECT * FROM carts c
            WHERE c.user_id = :userId
            FOR UPDATE
            """,
    nativeQuery = true)
    Optional<Cart> findCartByUserId(@Param("userId") UUID userId);
}
