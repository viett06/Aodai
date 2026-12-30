package com.viet.aodai.order.controller;

import com.viet.aodai.core.common.waraperApi.ApiResponse;
import com.viet.aodai.order.domain.enumeration.OrderStatus;
import com.viet.aodai.order.domain.response.OrderResponse;
import com.viet.aodai.order.service.OrderService;
import com.viet.aodai.shipment.domain.request.ShipmentRequest;
import com.viet.aodai.shipment.domain.response.ShipmentResponse;
import com.viet.aodai.shipment.service.ShipmentService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Admin xem đơn của mọi khách và nhập mã vận đơn. Đổi trạng thái đơn thì dùng PATCH /api/v1/orders/{orderId}/confirm. */
@RestController
@RequestMapping("/api/v1/admin/orders")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class AdminOrderController {

    private final OrderService orderService;
    private final ShipmentService shipmentService;

    /**
     * List orders of all customers, newest first
     * GET /api/v1/admin/orders, keyword matches order number, username or email
     */
    @GetMapping
    public ResponseEntity<ApiResponse<Page<OrderResponse>>> searchOrders(
            @RequestParam(required = false) OrderStatus status,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "0") @Min(0) @Max(100_000) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                "Orders retrieved successfully",
                orderService.searchOrders(status, keyword, PageRequest.of(page, size))
        ));
    }

    /**
     * Get any order with its customer, items and history
     * GET /api/v1/admin/orders/{orderId}
     */
    @GetMapping("/{orderId}")
    public ResponseEntity<ApiResponse<OrderResponse>> getOrder(@PathVariable Long orderId) {
        return ResponseEntity.ok(ApiResponse.success(
                "Order retrieved successfully",
                orderService.getAnyOrder(orderId)
        ));
    }

    /**
     * Set carrier, tracking number and expected delivery date
     * PUT /api/v1/admin/orders/{orderId}/shipment
     */
    @PutMapping("/{orderId}/shipment")
    public ResponseEntity<ApiResponse<ShipmentResponse>> updateShipment(
            @PathVariable Long orderId,
            @Valid @RequestBody ShipmentRequest request
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                "Shipment updated successfully",
                shipmentService.updateShipment(orderId, request)
        ));
    }
}
