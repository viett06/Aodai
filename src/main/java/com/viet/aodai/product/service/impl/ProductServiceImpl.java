package com.viet.aodai.product.service.impl;

import com.viet.aodai.core.common.exception.AuthException;
import com.viet.aodai.core.common.exception.ResourceNotFoundException;
import com.viet.aodai.product.domain.dto.CategoryDTO;
import com.viet.aodai.product.domain.dto.InventoryDTO;
import com.viet.aodai.product.domain.dto.ProductSearchResultDTO;
import com.viet.aodai.product.domain.entity.Category;
import com.viet.aodai.product.domain.entity.Inventory;
import com.viet.aodai.product.domain.entity.Product;
import com.viet.aodai.product.domain.mapper.ProductMapper;
import com.viet.aodai.product.domain.request.ProductRequest;
import com.viet.aodai.product.domain.request.ProductSearchRequestDTO;
import com.viet.aodai.product.domain.response.ProductResponse;
import com.viet.aodai.product.repository.CategoryRepository;
import com.viet.aodai.product.repository.InventoryRepository;
import com.viet.aodai.product.repository.ProductRepository;
import com.viet.aodai.product.service.ProductService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
public class ProductServiceImpl implements ProductService {

    private final ProductMapper productMapper;
    private final CategoryRepository categoryRepository;
    private final InventoryRepository inventoryRepository;
    private final ProductRepository productRepository;

    @Transactional
    @Override
    public ProductResponse createProduct(ProductRequest productRequest) {

        Category category = categoryRepository.findById(productRequest.getCategoryId())
                .orElseThrow(()-> new AuthException("category not found"));

        // toProduct() upload ảnh lên S3, nên chỉ gọi khi đã chắc category tồn tại
        Product product = productMapper.toProduct(productRequest);
        product.setCategory(category);
        productRepository.save(product);

        // inventory giữ khóa ngoại product_id nên phải lưu sau product
        Inventory inventory = new Inventory();
        inventory.setQuantity(productRequest.getQuantity());
        inventory.setProduct(product);
        inventoryRepository.save(inventory);

        product.setInventory(inventory);

        return buildProductResponse(product);
    }

    @Transactional
    @Override
    public ProductResponse updateProduct(Long productId, ProductRequest productRequest) {
        Product product = findProduct(productId);
        Category category = categoryRepository.findById(productRequest.getCategoryId())
                .orElseThrow(()-> new AuthException("category not found"));

        productMapper.updateProduct(product, productRequest);
        product.setCategory(category);

        if (productRequest.getQuantity() != null) {
            Inventory inventory = product.getInventory();
            if (inventory == null) {
                inventory = new Inventory();
                inventory.setProduct(product);
                product.setInventory(inventory);
            }
            inventory.setQuantity(productRequest.getQuantity());
            inventoryRepository.save(inventory);
        }

        return buildProductResponse(product);
    }

    @Transactional
    @Override
    public void deleteProduct(Long productId) {
        findProduct(productId).setDeleted(true);
    }

    @Transactional(readOnly = true)
    @Override
    public ProductResponse getProduct(Long productId) {
        return buildProductResponse(findProduct(productId));
    }

    private Product findProduct(Long productId) {
        return productRepository.findByIdAndDeletedFalse(productId)
                .orElseThrow(() -> new ResourceNotFoundException("Product not found"));
    }

    @Override
    public List<String> getBrands() {
        return productRepository.findBrands();
    }

    private ProductResponse buildProductResponse(Product product) {
        Category category = product.getCategory();
        CategoryDTO categoryDTO = new CategoryDTO();
        categoryDTO.setId(category.getCategoryId());
        categoryDTO.setName(category.getCategoryName());

        ProductResponse productResponse = productMapper.toProductResponse(product);
        productResponse.setCategoryDTO(categoryDTO);

        // Sản phẩm thêm thẳng vào database có thể chưa có dòng inventory
        Inventory inventory = product.getInventory();
        if (inventory != null) {
            InventoryDTO inventoryDTO = new InventoryDTO();
            inventoryDTO.setInventoryId(inventory.getInventoryId());
            inventoryDTO.setQuantity(inventory.getQuantity());
            productResponse.setInventoryDTO(inventoryDTO);
        }
        return productResponse;
    }

    @Override
    public Page<ProductSearchResultDTO> searchProducts(ProductSearchRequestDTO requestDTO, Pageable pageable) {
        return productRepository.searchProducts(requestDTO, pageable);
    }
}
