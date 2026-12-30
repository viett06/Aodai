package com.viet.aodai.shipment.domain.request;

import jakarta.validation.constraints.Size;
import lombok.*;

import java.time.LocalDate;

@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class ShipmentRequest {
    @Size(max = 100)
    private String carrier;

    @Size(max = 50)
    private String trackingNumber;

    private LocalDate estimatedDelivery;
}
