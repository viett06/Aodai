package com.viet.aodai.payment.repository;

import com.viet.aodai.payment.domain.entity.Payment;
import com.viet.aodai.payment.repository.impl.PaymentRepositoryImpl;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface PaymentRepository extends JpaRepository<Payment, Long>, PaymentRepositoryImpl {
    @Query(
            value = """
                    SELECT * FROM payments p
                    WHERE p.order_id = :orderId
                    """,
            nativeQuery = true
    )
    Optional<Payment> findPaymentByOrderId(@Param("orderId") Long orderId);

    @Query("select p from Payment p join fetch p.order o where o.id = :orderId and o.user.userId = :userId")
    Optional<Payment> findByOrderIdAndUserId(@Param("orderId") Long orderId, @Param("userId") UUID userId);

    @Query("select p.order.id from Payment p where p.id = :paymentId")
    Optional<Long> findOrderIdByPaymentId(@Param("paymentId") Long paymentId);

    // Lưu lần tạo link mới nhất. Trả về 0 nếu payment không còn chờ thanh toán
    @Transactional
    @Modifying
    @Query("""
            update Payment p set p.gatewayRef = :gatewayRef, p.qrUrl = :qrUrl
            where p.id = :paymentId and p.status = PENDING and p.transactionId is null
            """)
    int saveAttempt(@Param("paymentId") Long paymentId,
                    @Param("gatewayRef") String gatewayRef,
                    @Param("qrUrl") String qrUrl);

    // Có transactionId nghĩa là cổng đang kiểm tra giao dịch, không được tự hủy
    @Query("""
            select p.id from Payment p
            where p.status = PENDING and p.transactionId is null
            and p.paymentMethod not in (COD, BANK_TRANSFER)
            and p.order.status = PENDING
            and p.createdAt < :createdBefore
            """)
    List<Long> findUnpaidOnlinePaymentIds(@Param("createdBefore") LocalDateTime createdBefore);
}
