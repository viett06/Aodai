package com.viet.aodai.shipment.service.impl;

import com.viet.aodai.core.common.exception.InvalidOrderStateException;
import com.viet.aodai.core.common.exception.ResourceNotFoundException;
import com.viet.aodai.order.domain.entity.Order;
import com.viet.aodai.order.repository.OrderRepository;
import com.viet.aodai.shipment.domain.entity.Shipment;
import com.viet.aodai.shipment.domain.enumeration.ShipmentStatus;
import com.viet.aodai.shipment.domain.enumeration.ShippingMethod;
import com.viet.aodai.shipment.domain.mapper.ShipmentMapper;
import com.viet.aodai.shipment.domain.request.ShipmentRequest;
import com.viet.aodai.shipment.domain.response.ShipmentResponse;
import com.viet.aodai.shipment.domain.response.ShippingOptionResponse;
import com.viet.aodai.shipment.service.ShipmentService;
import com.viet.aodai.shipment.service.ShippingProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;

@Service
@RequiredArgsConstructor
@Slf4j
@EnableConfigurationProperties(ShippingProperties.class)
public class ShipmentServiceImpl implements ShipmentService {
    private final ShippingProperties shipping;
    private final OrderRepository orderRepository;

    @Override
    public List<ShippingOptionResponse> getOptions(BigDecimal subtotal) {
        return Arrays.stream(ShippingMethod.values())
                .map(method -> {
                    ShippingProperties.Option option = shipping.option(method);
                    boolean canBeFree = method == ShippingMethod.STANDARD && shipping.freeFrom().signum() > 0;
                    return ShippingOptionResponse.builder()
                            .method(method)
                            .fee(shipping.fee(method, subtotal))
                            .minDays(option.minDays())
                            .maxDays(option.maxDays())
                            .freeFrom(canBeFree ? shipping.freeFrom() : null)
                            .build();
                })
                .toList();
    }

    @Override
    public void addShipment(Order order, ShippingMethod method, String recipientName, String recipientPhone) {
        BigDecimal fee = shipping.fee(method, order.getTotalAmount());

        // Được lưu cùng order nhờ cascade
        order.setShipment(Shipment.builder()
                .order(order)
                .shippingMethod(method)
                .status(ShipmentStatus.PENDING)
                .recipientName(recipientName)
                .recipientPhone(recipientPhone)
                .shippingAddress(order.getShippingAddress())
                .shippingCost(fee)
                .estimatedDelivery(LocalDate.now().plusDays(shipping.option(method).maxDays()))
                .build());
        order.setTotalAmount(order.getTotalAmount().add(fee));
    }

    @Override
    @Transactional
    public ShipmentResponse updateShipment(Long orderId, ShipmentRequest request) {
        Order order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found"));
        Shipment shipment = order.getShipment();

        if (shipment.getStatus() == ShipmentStatus.DELIVERED || shipment.getStatus() == ShipmentStatus.CANCELLED) {
            throw new InvalidOrderStateException("Cannot change shipment with status: " + shipment.getStatus());
        }

        shipment.setCarrier(request.getCarrier());
        shipment.setTrackingNumber(request.getTrackingNumber());
        shipment.setEstimatedDelivery(request.getEstimatedDelivery());

        log.info("Shipment of order {} updated: {} {}", orderId, request.getCarrier(), request.getTrackingNumber());
        return ShipmentMapper.toShipmentResponse(shipment);
    }
}
