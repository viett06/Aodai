package com.viet.aodai.shipment.domain.mapper;

import com.viet.aodai.shipment.domain.entity.Shipment;
import com.viet.aodai.shipment.domain.response.ShipmentResponse;

public class ShipmentMapper {
    public static ShipmentResponse toShipmentResponse(Shipment shipment) {
        return ShipmentResponse.builder()
                .shippingMethod(shipment.getShippingMethod())
                .shippingCost(shipment.getShippingCost())
                .status(shipment.getStatus())
                .recipientName(shipment.getRecipientName())
                .recipientPhone(shipment.getRecipientPhone())
                .carrier(shipment.getCarrier())
                .trackingNumber(shipment.getTrackingNumber())
                .estimatedDelivery(shipment.getEstimatedDelivery())
                .actualDelivery(shipment.getActualDelivery())
                .build();
    }
}
