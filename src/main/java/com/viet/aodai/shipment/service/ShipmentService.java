package com.viet.aodai.shipment.service;

import com.viet.aodai.order.domain.entity.Order;
import com.viet.aodai.shipment.domain.enumeration.ShippingMethod;
import com.viet.aodai.shipment.domain.request.ShipmentRequest;
import com.viet.aodai.shipment.domain.response.ShipmentResponse;
import com.viet.aodai.shipment.domain.response.ShippingOptionResponse;

import java.math.BigDecimal;
import java.util.List;

public interface ShipmentService {
    // subtotal: tiền hàng, chưa gồm phí giao
    List<ShippingOptionResponse> getOptions(BigDecimal subtotal);

    // Gọi khi đơn đã có đủ sản phẩm và chưa lưu: cộng phí giao vào tổng tiền của đơn
    void addShipment(Order order, ShippingMethod method, String recipientName, String recipientPhone);

    // Dành cho admin: thay cả ba trường, trường nào null thì xóa
    ShipmentResponse updateShipment(Long orderId, ShipmentRequest request);
}
