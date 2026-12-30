package com.viet.aodai.shipment.controller;

import com.viet.aodai.core.common.waraperApi.ApiResponse;
import com.viet.aodai.shipment.domain.response.ShippingOptionResponse;
import com.viet.aodai.shipment.service.ShipmentService;
import jakarta.validation.constraints.PositiveOrZero;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.List;

@RestController
@RequestMapping("/api/v1/shipping")
@RequiredArgsConstructor
public class ShippingController {
    private final ShipmentService shipmentService;

    /**
     * List shipping methods and their fees for an order of this subtotal (public)
     * GET /api/v1/shipping/options?subtotal=350000
     */
    @GetMapping("/options")
    public ResponseEntity<ApiResponse<List<ShippingOptionResponse>>> getOptions(
            @RequestParam @PositiveOrZero BigDecimal subtotal
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                "Shipping options retrieved successfully",
                shipmentService.getOptions(subtotal)
        ));
    }
}
