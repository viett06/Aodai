package com.viet.aodai.product;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.viet.aodai.auth.domain.security.JwtTokenProvider;
import com.viet.aodai.user.domain.entity.User;
import com.viet.aodai.user.domain.enumeration.UserRole;
import com.viet.aodai.user.domain.enumeration.UserStatus;
import com.viet.aodai.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectResponse;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Admin tạo danh mục và sản phẩm qua HTTP; S3 được giả lập. */
@SpringBootTest(properties = {"aws.access.key=test", "aws.secret.key=test",
        "aws.region=ap-southeast-1", "aws.bucket.name=test-bucket"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ProductAdminTest {

    private static final MockMultipartFile PNG = new MockMultipartFile("image", "photo.png", "image/png", new byte[]{1, 2});

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired UserRepository users;
    @Autowired JwtTokenProvider tokens;
    @MockitoBean S3Client s3;

    private String adminToken;
    private String customerToken;

    @BeforeEach
    void setUp() {
        for (String table : List.of("order_history", "order_items", "payments", "shipments", "orders",
                "cart_items", "carts", "inventory", "products", "category", "users")) {
            jdbc.update("delete from " + table);
        }
        adminToken = tokens.generateAccessToken(user("admin", UserRole.ADMIN));
        customerToken = tokens.generateAccessToken(user("alice", UserRole.CUSTOMER));

        when(s3.putObject(any(PutObjectRequest.class), any(RequestBody.class)))
                .thenReturn(PutObjectResponse.builder().build());
    }

    @Test
    void createdProductCanBeFoundAndOrdered() throws Exception {
        long categoryId = createCategory();

        JsonNode product = data(createProduct(adminToken, PNG, form(categoryId))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.categoryDTO.name").value("Cưới"))
                .andExpect(jsonPath("$.data.inventoryDTO.quantity").value(5)));

        mvc.perform(get("/api/v1/products/search").param("keyword", "đỏ"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(product.get("id").asLong()))
                .andExpect(jsonPath("$.content[0].image").value(product.get("image").asText()))
                .andExpect(jsonPath("$.content[0].stockQuantity").value(5));

        mvc.perform(post("/api/v1/orders/direct").header("Authorization", "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("productId", product.get("id").asLong(),
                                "quantity", 2, "recipientName", "Lan", "recipientPhone", "0912345678", "shippingAddress", "Ha Noi", "paymentMethod", "COD"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.totalAmount").value(4_000_000));
    }

    @Test
    void imageExtensionComesFromItsTypeNotItsName() throws Exception {
        MockMultipartFile image = new MockMultipartFile("image", "evil.html", "image/png", new byte[]{1});

        String url = data(createProduct(adminToken, image, form(createCategory()))
                .andExpect(status().isCreated())).get("image").asText();

        ArgumentCaptor<PutObjectRequest> upload = ArgumentCaptor.forClass(PutObjectRequest.class);
        verify(s3).putObject(upload.capture(), any(RequestBody.class));
        assertThat(upload.getValue().key()).endsWith(".png");
        assertThat(upload.getValue().contentType()).isEqualTo("image/png");
        assertThat(upload.getValue().acl()).isNull();
        assertThat(url).isEqualTo("https://test-bucket.s3.ap-southeast-1.amazonaws.com/" + upload.getValue().key());
        verify(s3, never()).deleteObject(any(DeleteObjectRequest.class));
    }

    @Test
    void onlyAdminCanCreate() throws Exception {
        long categoryId = createCategory();

        createProduct(customerToken, PNG, form(categoryId)).andExpect(status().isForbidden());
        createCategory(customerToken, "Khác").andExpect(status().isForbidden());
        mvc.perform(multipart("/api/v1/products").file(PNG)).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/categories").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());

        assertThat(count("products")).isZero();
        verifyNoInteractions(s3);
    }

    @Test
    void invalidProductsAreRejectedBeforeUploading() throws Exception {
        long categoryId = createCategory();
        MockMultipartFile html = new MockMultipartFile("image", "a.png", "text/html", new byte[]{1});
        MockMultipartFile empty = new MockMultipartFile("image", "a.png", "image/png", new byte[0]);

        expectFieldError("image", null, form(categoryId));
        expectFieldError("imageTypeValid", html, form(categoryId));
        expectFieldError("imageTypeValid", empty, form(categoryId));
        expectFieldError("name", PNG, form(categoryId, "name", ""));
        expectFieldError("quantity", PNG, form(categoryId, "quantity", "-1"));
        expectFieldError("price", PNG, form(categoryId, "price", "0"));
        expectFieldError("price", PNG, form(categoryId, "price", "100000000")); // vượt NUMERIC(10,2)
        createProduct(adminToken, PNG, form(categoryId + 999)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("category not found"));

        assertThat(count("products")).isZero();
        verifyNoInteractions(s3);
    }

    @Test
    void nothingIsSavedWhenUploadFails() throws Exception {
        long categoryId = createCategory();
        when(s3.putObject(any(PutObjectRequest.class), any(RequestBody.class)))
                .thenThrow(SdkClientException.create("S3 is down"));

        createProduct(adminToken, PNG, form(categoryId)).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.message").isNotEmpty());

        assertThat(count("products")).isZero();
        assertThat(count("inventory")).isZero();
    }

    @Test
    void uploadedImageIsDeletedWhenDatabaseFails() throws Exception {
        long categoryId = createCategory();
        jdbc.execute("alter table inventory add constraint fail_on_7777 check (quantity <> 7777)");
        try {
            assertThatThrownBy(() -> createProduct(adminToken, PNG, form(categoryId, "quantity", "7777")))
                    .hasRootCauseInstanceOf(java.sql.SQLException.class)
                    .hasCauseInstanceOf(DataIntegrityViolationException.class);
        } finally {
            jdbc.execute("alter table inventory drop constraint fail_on_7777");
        }

        ArgumentCaptor<PutObjectRequest> upload = ArgumentCaptor.forClass(PutObjectRequest.class);
        ArgumentCaptor<DeleteObjectRequest> delete = ArgumentCaptor.forClass(DeleteObjectRequest.class);
        verify(s3).putObject(upload.capture(), any(RequestBody.class));
        verify(s3).deleteObject(delete.capture());
        assertThat(delete.getValue().key()).isEqualTo(upload.getValue().key());
        assertThat(count("products")).isZero();
    }

    // ---------------------------------------------------------------- sửa, xóa

    @Test
    void updateKeepsImageAndStockUnlessSent() throws Exception {
        long categoryId = createCategory();
        JsonNode product = data(createProduct(adminToken, PNG, form(categoryId)));
        long id = product.get("id").asLong();
        String oldImage = product.get("image").asText();
        Map<String, String> changes = form(categoryId, "name", "Áo dài tím", "price", "1500000");
        changes.remove("quantity");

        updateProduct(adminToken, id, null, changes).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("Áo dài tím"))
                .andExpect(jsonPath("$.data.price").value(1_500_000))
                .andExpect(jsonPath("$.data.image").value(oldImage))
                .andExpect(jsonPath("$.data.inventoryDTO.quantity").value(5));
        verify(s3, never()).deleteObject(any(DeleteObjectRequest.class));

        String newImage = data(updateProduct(adminToken, id, PNG, form(categoryId, "quantity", "9"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.inventoryDTO.quantity").value(9))).get("image").asText();
        ArgumentCaptor<DeleteObjectRequest> delete = ArgumentCaptor.forClass(DeleteObjectRequest.class);
        verify(s3).deleteObject(delete.capture());
        assertThat(newImage).isNotEqualTo(oldImage);
        assertThat(oldImage).endsWith(delete.getValue().key());
        mvc.perform(get("/api/v1/products/" + id)).andExpect(jsonPath("$.data.image").value(newImage));
    }

    @Test
    void failedUpdateKeepsOldImage() throws Exception {
        long categoryId = createCategory();
        long id = data(createProduct(adminToken, PNG, form(categoryId))).get("id").asLong();
        when(s3.putObject(any(PutObjectRequest.class), any(RequestBody.class)))
                .thenThrow(SdkClientException.create("S3 is down"));

        updateProduct(adminToken, id, PNG, form(categoryId, "name", "Tên mới")).andExpect(status().isServiceUnavailable());
        updateProduct(adminToken, id, null, form(categoryId, "price", "0")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.price").isNotEmpty());

        verify(s3, never()).deleteObject(any(DeleteObjectRequest.class));
        mvc.perform(get("/api/v1/products/" + id)).andExpect(jsonPath("$.data.name").value("Áo dài đỏ"));
    }

    @Test
    void deletedProductLeavesTheShopButStaysInPastOrders() throws Exception {
        long id = data(createProduct(adminToken, PNG, form(createCategory()))).get("id").asLong();
        long orderId = data(order(id).andExpect(status().isCreated())).get("orderId").asLong();
        send(post("/api/v1/cart/items"), customerToken, Map.of("productId", id, "quantity", 1)).andExpect(status().isOk());

        send(delete("/api/v1/products/" + id), adminToken, null).andExpect(status().isOk());

        mvc.perform(get("/api/v1/products/" + id)).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/products/search")).andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(get("/api/v1/products/brands")).andExpect(jsonPath("$.data").isEmpty());
        send(get("/api/v1/orders/" + orderId), customerToken, null)
                .andExpect(jsonPath("$.data.items[0].productName").value("Áo dài đỏ"));

        // còn trong giỏ nhưng không mua được, kể cả khi hàng được trả về kho
        send(patch("/api/v1/orders/" + orderId + "/cancel"), customerToken, null).andExpect(status().isOk());
        send(get("/api/v1/cart"), customerToken, null)
                .andExpect(jsonPath("$.data.items[0].available").value(false))
                .andExpect(jsonPath("$.data.items[0].stockQuantity").value(0));
        order(id).andExpect(status().isConflict());
        send(post("/api/v1/orders/" + orderId + "/reorder").param("paymentMethod", "COD"), customerToken, null)
                .andExpect(status().isConflict());
        send(post("/api/v1/cart/items"), customerToken, Map.of("productId", id, "quantity", 1))
                .andExpect(status().isConflict());

        send(delete("/api/v1/products/" + id), adminToken, null).andExpect(status().isNotFound());
        updateProduct(adminToken, id, null, form(1)).andExpect(status().isNotFound());
    }

    @Test
    void onlyAdminCanUpdateOrDelete() throws Exception {
        long categoryId = createCategory();
        long id = data(createProduct(adminToken, PNG, form(categoryId))).get("id").asLong();

        updateProduct(customerToken, id, null, form(categoryId)).andExpect(status().isForbidden());
        send(delete("/api/v1/products/" + id), customerToken, null).andExpect(status().isForbidden());
        mvc.perform(delete("/api/v1/products/" + id)).andExpect(status().isUnauthorized());

        mvc.perform(get("/api/v1/products/" + id)).andExpect(status().isOk());
    }

    @Test
    void categoryNameMustBeUniqueIgnoringCase() throws Exception {
        createCategory(adminToken, "  Wedding ").andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.categoryName").value("Wedding"))
                .andExpect(jsonPath("$.data.createAt").isNotEmpty());

        createCategory(adminToken, "WEDDING").andExpect(status().isConflict());
        createCategory(adminToken, " ").andExpect(status().isBadRequest());
        assertThat(count("category")).isEqualTo(1);
    }

    // ---------------------------------------------------------------- helpers

    private User user(String name, UserRole role) {
        User user = new User();
        user.setUsername(name);
        user.setEmail(name + "@example.com");
        user.setPasswordHash("not-used");
        user.setRole(role);
        user.setStatus(UserStatus.ACTIVE);
        return users.save(user);
    }

    private long createCategory() throws Exception {
        return data(createCategory(adminToken, "Cưới").andExpect(status().isCreated())).get("categoryId").asLong();
    }

    private ResultActions createCategory(String token, String name) throws Exception {
        return mvc.perform(post("/api/v1/categories").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("name", name))));
    }

    private Map<String, String> form(long categoryId, String... overrides) {
        Map<String, String> form = new HashMap<>(Map.of("name", "Áo dài đỏ", "description", "Lụa", "brand", "Thái Tuấn",
                "price", "2000000", "categoryId", String.valueOf(categoryId), "quantity", "5"));
        for (int i = 0; i < overrides.length; i += 2) {
            form.put(overrides[i], overrides[i + 1]);
        }
        return form;
    }

    private ResultActions createProduct(String token, MockMultipartFile image, Map<String, String> form) throws Exception {
        MockMultipartHttpServletRequestBuilder request = multipart("/api/v1/products");
        if (image != null) {
            request.file(image);
        }
        form.forEach(request::param);
        return mvc.perform(request.header("Authorization", "Bearer " + token));
    }

    private ResultActions updateProduct(String token, long id, MockMultipartFile image, Map<String, String> form)
            throws Exception {
        MockMultipartHttpServletRequestBuilder request = multipart(HttpMethod.PUT, "/api/v1/products/" + id);
        if (image != null) {
            request.file(image);
        }
        form.forEach(request::param);
        return mvc.perform(request.header("Authorization", "Bearer " + token));
    }

    private ResultActions order(long productId) throws Exception {
        return send(post("/api/v1/orders/direct"), customerToken, Map.of("productId", productId, "quantity", 1,
                "recipientName", "Lan", "recipientPhone", "0912345678", "shippingAddress", "Ha Noi", "paymentMethod", "COD"));
    }

    private ResultActions send(MockHttpServletRequestBuilder request, String token, Object body) throws Exception {
        request.header("Authorization", "Bearer " + token);
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        }
        return mvc.perform(request);
    }

    private void expectFieldError(String field, MockMultipartFile image, Map<String, String> form) throws Exception {
        createProduct(adminToken, image, form).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$." + field).isNotEmpty());
    }

    private JsonNode data(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString()).get("data");
    }

    private int count(String table) {
        return jdbc.queryForObject("select count(*) from " + table, Integer.class);
    }
}
