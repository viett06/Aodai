package com.viet.aodai.cart.service.impl;

import com.viet.aodai.cart.domain.dto.request.AddCartItemRequest;
import com.viet.aodai.cart.domain.dto.response.CartResponse;
import com.viet.aodai.cart.domain.entity.Cart;
import com.viet.aodai.cart.domain.entity.CartItem;
import com.viet.aodai.cart.domain.mapper.CartMapper;
import com.viet.aodai.cart.repository.CartRepository;
import com.viet.aodai.cart.service.CartService;
import com.viet.aodai.core.common.exception.AuthException;
import com.viet.aodai.core.common.exception.InsufficientStockException;
import com.viet.aodai.product.domain.entity.Product;
import com.viet.aodai.product.repository.InventoryRepository;
import com.viet.aodai.product.repository.ProductRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Giỏ hàng không giữ kho: ở đây chỉ kiểm tra để báo sớm, kho được trừ thật khi đặt hàng.
 */
@Service
@RequiredArgsConstructor
public class CartServiceImpl implements CartService {
    private final CartRepository cartRepository;
    private final ProductRepository productRepository;
    private final InventoryRepository inventoryRepository;

    @Override
    @Transactional(readOnly = true)
    public CartResponse getCart(UUID userId) {
        return cartRepository.findWithItemsByUserId(userId)
                .map(CartMapper::toCartResponse)
                .orElseGet(CartMapper::emptyCart);
    }

    @Override
    @Transactional
    public CartResponse addItem(UUID userId, AddCartItemRequest request) {
        Product product = productRepository.findById(request.getProductId())
                .orElseThrow(() -> new AuthException("Product not found"));

        cartRepository.createIfAbsent(userId);
        Cart cart = cartRepository.findCartByUserId(userId)
                .orElseThrow(() -> new AuthException("Cart not found for user: " + userId));

        // Sản phẩm đã có trong giỏ thì cộng dồn
        CartItem item = findItem(cart, product.getId()).orElse(null);
        int quantity = request.getQuantity() + (item == null ? 0 : item.getQuantity());
        checkQuantity(product, quantity);

        if (item == null) {
            item = new CartItem();
            item.setCart(cart);
            item.setProduct(product);
            cart.getItems().add(item);
        }
        item.setQuantity(quantity);
        item.setPrice(product.getPrice());

        return save(cart);
    }

    @Override
    @Transactional
    public CartResponse updateQuantity(UUID userId, Long productId, int quantity) {
        Cart cart = cartRepository.findCartByUserId(userId)
                .orElseThrow(() -> new AuthException("Product is not in cart"));
        CartItem item = findItem(cart, productId)
                .orElseThrow(() -> new AuthException("Product is not in cart"));

        checkQuantity(item.getProduct(), quantity);
        item.setQuantity(quantity);

        return save(cart);
    }

    @Override
    @Transactional
    public CartResponse removeItem(UUID userId, Long productId) {
        return change(userId, cart -> cart.getItems().removeIf(item -> item.getProduct().getId().equals(productId)));
    }

    @Override
    @Transactional
    public CartResponse clear(UUID userId) {
        return change(userId, cart -> cart.getItems().clear());
    }

    private CartResponse change(UUID userId, Consumer<Cart> action) {
        Optional<Cart> cart = cartRepository.findCartByUserId(userId);
        if (cart.isEmpty()) {
            return CartMapper.emptyCart();
        }
        action.accept(cart.get());
        return save(cart.get());
    }

    // Cart đang được Hibernate quản lý, chỉ cần flush để item mới có id
    private CartResponse save(Cart cart) {
        cart.setUpdatedAt(LocalDateTime.now());
        cartRepository.flush();
        return CartMapper.toCartResponse(cart);
    }

    private Optional<CartItem> findItem(Cart cart, Long productId) {
        return cart.getItems().stream()
                .filter(item -> item.getProduct().getId().equals(productId))
                .findFirst();
    }

    private void checkQuantity(Product product, int quantity) {
        if (quantity > CartItem.MAX_QUANTITY) {
            throw new AuthException("Cannot have more than " + CartItem.MAX_QUANTITY + " of the same product in cart");
        }
        int stock = inventoryRepository.findQuantityByProduct(product.getId()).orElse(0);
        if (quantity > stock) {
            throw new InsufficientStockException(
                    "Insufficient stock for product: " + product.getName(), product.getId(), stock, quantity);
        }
    }
}
