package com.viet.aodai.order.repository;

import com.viet.aodai.order.domain.entity.Order;
import com.viet.aodai.order.domain.enumeration.OrderStatus;
import com.viet.aodai.order.repository.impl.OrderRepositoryImpl;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface OrderRepository extends JpaRepository<Order,Long>, OrderRepositoryImpl {

    // Khóa đơn khi đổi trạng thái, để hủy và xác nhận cùng lúc không ghi đè nhau
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from Order o where o.id = :id")
    Optional<Order> findByIdForUpdate(@Param("id") Long id);

    // payment và shipment luôn được tải cùng đơn, lấy chung một câu lệnh thay vì hai câu cho mỗi đơn
    @EntityGraph(attributePaths = {"payment", "shipment"})
    @Query("select o from Order o where o.user.userId = :userId order by o.createdAt desc, o.id desc")
    Page<Order> findByUserId(@Param("userId") UUID userId, Pageable pageable);

    // Tìm bằng locate thay vì like, để % và _ trong từ khóa là ký tự thường. keyword phải là chữ thường.
    // user.cart cũng luôn được tải cùng user, nên lấy chung như trên
    @EntityGraph(attributePaths = {"payment", "shipment", "user.cart"})
    @Query("""
            select o from Order o
            where (:status is null or o.status = :status)
            and (:keyword = ''
                or locate(:keyword, lower(o.orderNumber)) > 0
                or locate(:keyword, lower(o.user.username)) > 0
                or locate(:keyword, lower(o.user.email)) > 0)
            order by o.createdAt desc, o.id desc
            """)
    Page<Order> searchOrders(@Param("status") OrderStatus status, @Param("keyword") String keyword, Pageable pageable);

    @Query("select o from Order o where o.id = :id and o.user.userId = :userId")
    Optional<Order> findByIdAndUserId(@Param("id") Long id, @Param("userId") UUID userId);

    @Query(
            value = """
                 SELECT * FROM orders
                 ORDER BY creted_at DESC
                 LIMIT 1
                  """,
            nativeQuery = true
    )
    Optional<Order> findOrderByCreated_at();
}
