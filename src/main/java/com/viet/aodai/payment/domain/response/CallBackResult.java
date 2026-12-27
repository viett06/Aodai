package com.viet.aodai.payment.domain.response;

import com.viet.aodai.payment.domain.enumeration.PaymentStatus;
import lombok.*;

import java.math.BigDecimal;

@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class CallBackResult {
    private PaymentStatus newStatus; // PENDING: cổng đang giữ tiền để kiểm tra, chưa có kết quả
    private String transactionId;
    private String reference; // mã mình đã gửi cho cổng lúc tạo thanh toán
    private BigDecimal amount;
    private boolean isValid;

    // Chữ ký sai thì mọi dữ liệu còn lại đều không đáng tin nên không trả ra
    public static CallBackResult invalid() {
        return CallBackResult.builder().isValid(false).build();
    }
}
