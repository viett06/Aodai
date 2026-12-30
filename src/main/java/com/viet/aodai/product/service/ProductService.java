package com.viet.aodai.product.service;

import com.viet.aodai.product.domain.dto.ProductSearchResultDTO;
import com.viet.aodai.product.domain.request.ProductRequest;
import com.viet.aodai.product.domain.request.ProductSearchRequestDTO;
import com.viet.aodai.product.domain.response.ProductResponse;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.List;

public interface ProductService {

    ProductResponse createProduct(ProductRequest productRequest);
    ProductResponse updateProduct(Long productId, ProductRequest productRequest);
    void deleteProduct(Long productId);
    ProductResponse getProduct(Long productId);
    List<String> getBrands();

    Page<ProductSearchResultDTO> searchProducts(ProductSearchRequestDTO requestDTO, Pageable pageable);
}
