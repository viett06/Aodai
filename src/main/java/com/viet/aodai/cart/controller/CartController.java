package com.viet.aodai.cart.controller;

import com.viet.aodai.cart.domain.dto.request.AddCartItemRequest;
import com.viet.aodai.cart.domain.dto.request.UpdateCartItemRequest;
import com.viet.aodai.cart.domain.dto.response.CartResponse;
import com.viet.aodai.cart.service.CartService;
import com.viet.aodai.core.common.waraperApi.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

/** Giỏ hàng của người đang đăng nhập. Mọi API đều trả về giỏ mới nhất. */
@RestController
@RequestMapping("/api/v1/cart")
@RequiredArgsConstructor
public class CartController {
    private final CartService cartService;

    @GetMapping
    public ResponseEntity<ApiResponse<CartResponse>> getCart(@AuthenticationPrincipal Jwt jwt) {
        return ok("Cart retrieved successfully", cartService.getCart(userId(jwt)));
    }

    @PostMapping("/items")
    public ResponseEntity<ApiResponse<CartResponse>> addItem(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody AddCartItemRequest request
    ) {
        return ok("Product added to cart", cartService.addItem(userId(jwt), request));
    }

    @PatchMapping("/items/{productId}")
    public ResponseEntity<ApiResponse<CartResponse>> updateQuantity(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable Long productId,
            @Valid @RequestBody UpdateCartItemRequest request
    ) {
        return ok("Cart updated successfully",
                cartService.updateQuantity(userId(jwt), productId, request.getQuantity()));
    }

    @DeleteMapping("/items/{productId}")
    public ResponseEntity<ApiResponse<CartResponse>> removeItem(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable Long productId
    ) {
        return ok("Product removed from cart", cartService.removeItem(userId(jwt), productId));
    }

    @DeleteMapping
    public ResponseEntity<ApiResponse<CartResponse>> clear(@AuthenticationPrincipal Jwt jwt) {
        return ok("Cart cleared successfully", cartService.clear(userId(jwt)));
    }

    private static UUID userId(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }

    private static ResponseEntity<ApiResponse<CartResponse>> ok(String message, CartResponse cart) {
        return ResponseEntity.ok(ApiResponse.success(message, cart));
    }
}
