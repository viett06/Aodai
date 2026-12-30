package com.viet.aodai.product.repository;

import com.viet.aodai.product.domain.entity.Inventory;
import com.viet.aodai.product.repository.custom.InventoryRepositoryCustom;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface InventoryRepository extends JpaRepository<Inventory,Long>, InventoryRepositoryCustom {

    // Kiểm tra và trừ kho trong một câu lệnh, để hai người mua cùng lúc không bán quá số lượng.
    // Trả về 0 nếu không đủ hàng hoặc sản phẩm đã xóa.
    @Modifying
    @Query(
            value = """
                    UPDATE inventory
                    SET quantity = quantity - :quantity, updated_at = NOW()
                    WHERE product_id = :productId
                    AND quantity >= :quantity
                    AND product_id NOT IN (SELECT id FROM products WHERE deleted)
                    """,
            nativeQuery = true
    )
    int decreaseStock(@Param("productId") Long productId, @Param("quantity") int quantity);

    @Modifying
    @Query(
            value = """
                    UPDATE inventory
                    SET quantity = quantity + :quantity, updated_at = NOW()
                    WHERE product_id = :productId
                    """,
            nativeQuery = true
    )
    int increaseStock(@Param("productId") Long productId, @Param("quantity") int quantity);

    @Query(
            value = """
                    SELECT CASE WHEN p.deleted THEN 0 ELSE i.quantity END
                    FROM inventory i JOIN products p ON p.id = i.product_id
                    WHERE i.product_id = :productId
                    """,
            nativeQuery = true
    )
    Optional<Integer> findQuantityByProduct(@Param("productId") Long productId);
}
