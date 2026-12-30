package com.viet.aodai.shipment.domain.response;

import com.viet.aodai.shipment.domain.enumeration.ShipmentStatus;
import com.viet.aodai.shipment.domain.enumeration.ShippingMethod;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDate;

@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class ShipmentResponse {
    private ShippingMethod shippingMethod;
    private BigDecimal shippingCost;
    private ShipmentStatus status;
    private String recipientName;
    private String recipientPhone;
    private String carrier;
    private String trackingNumber;
    private LocalDate estimatedDelivery;
    private LocalDate actualDelivery;
}
