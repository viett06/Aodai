package com.viet.aodai.shipment.service;

import com.viet.aodai.shipment.domain.enumeration.ShippingMethod;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.math.BigDecimal;

/** Bảng phí giao hàng, lấy từ shipping.* trong application.properties. */
@Validated
@ConfigurationProperties(prefix = "shipping")
public record ShippingProperties(
        // Đơn từ mức này được miễn phí giao tiêu chuẩn. 0 là không miễn phí
        @NotNull @PositiveOrZero BigDecimal freeFrom,
        @NotNull @Valid Option standard,
        @NotNull @Valid Option express
) {
    public record Option(@NotNull @PositiveOrZero BigDecimal fee, @PositiveOrZero int minDays, @PositiveOrZero int maxDays) {
    }

    public Option option(ShippingMethod method) {
        return switch (method) {
            case STANDARD -> standard;
            case EXPRESS -> express;
        };
    }

    public BigDecimal fee(ShippingMethod method, BigDecimal subtotal) {
        boolean isFree = method == ShippingMethod.STANDARD
                && freeFrom.signum() > 0
                && subtotal.compareTo(freeFrom) >= 0;
        return isFree ? BigDecimal.ZERO : option(method).fee();
    }
}
