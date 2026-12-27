package com.viet.aodai.payment.domain.request;

import jakarta.validation.constraints.NotNull;
import lombok.*;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PaymentInitiateRequest {
    @NotNull
    private Long orderId;

    private String returnUrl; // Optional, frontend cung cấp nếu cần customize
}
