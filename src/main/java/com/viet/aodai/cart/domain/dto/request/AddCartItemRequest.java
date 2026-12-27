package com.viet.aodai.cart.domain.dto.request;

import com.viet.aodai.cart.domain.entity.CartItem;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.*;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class AddCartItemRequest {
    @NotNull
    private Long productId;

    @NotNull
    @Min(1)
    @Max(CartItem.MAX_QUANTITY)
    private Integer quantity;
}
