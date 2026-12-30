package com.viet.aodai.shipment.domain.response;

import com.viet.aodai.shipment.domain.enumeration.ShippingMethod;
import lombok.*;

import java.math.BigDecimal;

@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class ShippingOptionResponse {
    private ShippingMethod method;
    private BigDecimal fee; // đã trừ ưu đãi miễn phí
    private int minDays;
    private int maxDays;
    private BigDecimal freeFrom; // null nếu cách giao này không có ưu đãi
}
