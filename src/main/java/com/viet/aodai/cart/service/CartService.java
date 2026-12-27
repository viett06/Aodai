package com.viet.aodai.cart.service;

import com.viet.aodai.cart.domain.dto.request.AddCartItemRequest;
import com.viet.aodai.cart.domain.dto.response.CartResponse;

import java.util.UUID;

public interface CartService {
    CartResponse getCart(UUID userId);

    CartResponse addItem(UUID userId, AddCartItemRequest request);

    CartResponse updateQuantity(UUID userId, Long productId, int quantity);

    CartResponse removeItem(UUID userId, Long productId);

    CartResponse clear(UUID userId);
}
