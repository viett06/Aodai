package com.viet.aodai.product.domain.request;

import com.viet.aodai.core.config.FileUpload;
import jakarta.validation.constraints.*;
import lombok.*;
import org.springframework.web.multipart.MultipartFile;

import java.math.BigDecimal;
import java.security.PrivateKey;

@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class ProductRequest {
    // Bắt buộc khi tạo. Khi sửa mà bỏ trống thì giữ ảnh và tồn kho cũ
    public interface OnCreate {}

    @NotBlank(message = "Product name is required and cannot be empty")
    @Size(min = 3, max = 100, message = "Product name must be between 3 and 100 characters")
    private String name;

    @Size(max = 2000, message = "Description must not exceed 2000 characters")
    private String description;

    @NotBlank(message = "Brand is required")
    @Size(min = 2, max = 100, message = "Brand must be between 2 and 100 characters")
    private String brand;

    @NotNull(message = "Image is required", groups = OnCreate.class)
    private MultipartFile image;

    @NotNull(message = "Price is required")
    @Positive(message = "Price must be greater than 0")
    // khớp với cột NUMERIC(10,2): tối đa 8 chữ số trước dấu phẩy
    @Digits(integer = 8, fraction = 2, message = "Price must have up to 8 digits with 2 decimal places")
    private BigDecimal price;

    @NotNull(message = "Category ID is required")
    @Positive(message = "Category ID must be a positive number")
    private Long categoryId;

    @NotNull(message = "Quantity is required", groups = OnCreate.class)
    @Min(value = 0, message = "Quantity must be between 0 and 10000")
    @Max(value = 10000, message = "Quantity must be between 0 and 10000")
    private Integer quantity;

    @AssertTrue(message = "Image must be a non-empty JPEG, PNG or WebP file")
    public boolean isImageTypeValid() {
        return image == null || FileUpload.isSupportedImage(image);
    }

}
