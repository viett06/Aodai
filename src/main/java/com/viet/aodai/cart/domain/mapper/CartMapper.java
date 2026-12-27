package com.viet.aodai.cart.domain.mapper;

import com.viet.aodai.cart.domain.dto.response.CartItemResponse;
import com.viet.aodai.cart.domain.dto.response.CartResponse;
import com.viet.aodai.cart.domain.entity.Cart;
import com.viet.aodai.cart.domain.entity.CartItem;
import com.viet.aodai.product.domain.entity.Product;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;

public class CartMapper {

    public static CartResponse toCartResponse(Cart cart) {
        return CartResponse.builder()
                .items(cart.getItems().stream()
                        .sorted(Comparator.comparing(CartItem::getId)) // theo thứ tự thêm vào giỏ
                        .map(CartMapper::toCartItemResponse)
                        .toList())
                .totalQuantity(cart.getItems().stream().mapToInt(CartItem::getQuantity).sum())
                .totalAmount(cart.getTotalAmount())
                .build();
    }

    public static CartResponse emptyCart() {
        return CartResponse.builder()
                .items(List.of())
                .totalQuantity(0)
                .totalAmount(BigDecimal.ZERO)
                .build();
    }

    private static CartItemResponse toCartItemResponse(CartItem item) {
        Product product = item.getProduct();
        int stock = product.getInventory() == null ? 0 : product.getInventory().getQuantity();
        return CartItemResponse.builder()
                .productId(product.getId())
                .productName(product.getName())
                .image(product.getImage())
                .unitPrice(product.getPrice())
                .quantity(item.getQuantity())
                .totalPrice(item.getTotalPrice())
                .stockQuantity(stock)
                .available(stock >= item.getQuantity())
                .build();
    }
}
