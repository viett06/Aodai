package com.viet.aodai.order.domain.mapper;

import com.viet.aodai.order.domain.entity.Order;
import com.viet.aodai.order.domain.response.OrderCustomerResponse;
import com.viet.aodai.order.domain.response.OrderResponse;
import com.viet.aodai.shipment.domain.mapper.ShipmentMapper;
import com.viet.aodai.user.domain.entity.User;
import com.viet.aodai.user.domain.response.UserResponse;
import lombok.*;
import org.springframework.stereotype.Component;

@Getter
@Setter
@Builder
@Component
public class OrderMapper {

    public static OrderResponse toOrderResponse(Order order){
       return OrderResponse.builder()
               .orderId(order.getId())
               .orderNumber(order.getOrderNumber())
               .orderType(order.getOrderType())
               .status(order.getStatus())
               .subtotal(order.getTotalAmount().subtract(order.getShipment().getShippingCost()))
               .totalAmount(order.getTotalAmount())
               .shippingAddress(order.getShippingAddress())
               .billingAddress(order.getBillingAddress())
               .notes(order.getNotes())
               .createdAt(order.getCreatedAt())
               .shipmentResponse(ShipmentMapper.toShipmentResponse(order.getShipment()))
               .build();
    }

    public static OrderCustomerResponse toCustomerResponse(User user){
        return OrderCustomerResponse.builder()
                .username(user.getUsername())
                .email(user.getEmail())
                .phoneNumber(user.getPhoneNumber())
                .build();
    }
}
