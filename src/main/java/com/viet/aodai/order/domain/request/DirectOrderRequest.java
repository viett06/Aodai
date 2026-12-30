package com.viet.aodai.order.domain.request;

import com.twilio.rest.api.v2010.account.call.Payment;
import com.viet.aodai.payment.domain.enumeration.PaymentMethod;
import com.viet.aodai.shipment.domain.enumeration.ShippingMethod;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.*;

@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class DirectOrderRequest {
    @NotNull
    private Long productId;

    @NotNull
    @Min(1)
    @Max(20)
    private Integer quantity;

    @NotBlank
    @Size(max = 100)
    private String recipientName;

    @NotBlank
    @Pattern(regexp = "[+]?[0-9 .\\-]{8,20}", message = "must be a phone number")
    @Size(max = 20)
    private String recipientPhone;

    @NotBlank
    private String shippingAddress;

    @NotNull
    @Builder.Default
    private ShippingMethod shippingMethod = ShippingMethod.STANDARD;

    private String billingAddress;

    private String notes;

    @NotNull
    private PaymentMethod paymentMethod;
}
