package com.viet.aodai.product;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Khách chưa đăng nhập tìm sản phẩm qua HTTP. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ProductSearchTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;

    private long wedding;
    private long school;
    private int day;

    @BeforeEach
    void setUp() {
        for (String table : List.of("order_history", "order_items", "payments", "shipments", "orders",
                "cart_items", "inventory", "products", "category")) {
            jdbc.update("delete from " + table);
        }
        wedding = category("Cưới");
        school = category("Học sinh");
        day = 0;
        product("Áo dài đỏ", "Thái Tuấn", "Lụa thêu rồng phượng", 2_000_000, wedding, 3);
        product("Áo dài trắng", "Việt Tiến", "Vải mềm, giảm 50% cho học sinh", 400_000, school, 0);
        product("Khăn đóng", "Thái Tuấn", "Đi kèm áo dài cưới", 150_000, wedding, 10);
    }

    @Test
    void returnsEveryFieldWithoutLogin() throws Exception {
        search("keyword", "đỏ").andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").isNumber())
                .andExpect(jsonPath("$.content[0].brand").value("Thái Tuấn"))
                .andExpect(jsonPath("$.content[0].description").value("Lụa thêu rồng phượng"))
                .andExpect(jsonPath("$.content[0].price").value(2_000_000))
                .andExpect(jsonPath("$.content[0].createdAt").isNotEmpty())
                .andExpect(jsonPath("$.content[0].categoryId").value(wedding))
                .andExpect(jsonPath("$.content[0].categoryName").value("Cưới"))
                .andExpect(jsonPath("$.content[0].stockQuantity").value(3));
    }

    @Test
    void keywordMatchesNameBrandAndDescriptionIgnoringCase() throws Exception {
        assertThat(names("keyword", "ÁO DÀI")).containsExactlyInAnyOrder("Áo dài đỏ", "Áo dài trắng", "Khăn đóng");
        assertThat(names("keyword", "việt")).containsExactly("Áo dài trắng");
        assertThat(names("keyword", "không có")).isEmpty();
    }

    @Test
    void keywordWithoutAccentsMatchesAccentedText() throws Exception {
        assertThat(names("keyword", "ao dai do")).containsExactly("Áo dài đỏ");
        assertThat(names("keyword", "KHAN DONG")).containsExactly("Khăn đóng");
        assertThat(names("keyword", "viet tien")).containsExactly("Áo dài trắng");
        // gõ có dấu thì phải đúng dấu: "đỏ" không ra "đóng"
        assertThat(names("keyword", "đỏ")).containsExactly("Áo dài đỏ");
        assertThat(names("keyword", "áo dái")).isEmpty();
    }

    @Test
    void likeWildcardsInKeywordAreLiteral() throws Exception {
        assertThat(names("keyword", "50%")).containsExactly("Áo dài trắng");
        assertThat(names("keyword", "%")).containsExactly("Áo dài trắng");
        assertThat(names("keyword", "_")).isEmpty();
        assertThat(names("keyword", "\\")).isEmpty();
    }

    @Test
    void filtersCanBeCombined() throws Exception {
        assertThat(names("categoryId", String.valueOf(school))).containsExactly("Áo dài trắng");
        assertThat(names("brand", "thái tuấn")).containsExactlyInAnyOrder("Áo dài đỏ", "Khăn đóng");
        assertThat(names("minPrice", "150000", "maxPrice", "400000"))
                .containsExactlyInAnyOrder("Khăn đóng", "Áo dài trắng");
        assertThat(names("inStock", "true")).containsExactlyInAnyOrder("Áo dài đỏ", "Khăn đóng");
        assertThat(names("inStock", "false")).containsExactly("Áo dài trắng");
        assertThat(names("brand", "Thái Tuấn", "maxPrice", "200000", "inStock", "true")).containsExactly("Khăn đóng");
    }

    @Test
    void sortsNewestFirstByDefaultAndByRequestedColumn() throws Exception {
        assertThat(names()).containsExactly("Khăn đóng", "Áo dài trắng", "Áo dài đỏ");
        assertThat(names("sortBy", "price", "sortDir", "asc")).containsExactly("Khăn đóng", "Áo dài trắng", "Áo dài đỏ");
        assertThat(names("sortBy", "price", "sortDir", "desc")).containsExactly("Áo dài đỏ", "Áo dài trắng", "Khăn đóng");
        // cột lạ bị bỏ qua, không được ghép vào SQL
        assertThat(names("sortBy", "p.id; drop table products", "sortDir", "x")).hasSize(3);
    }

    @Test
    void pagesNeverRepeatOrSkipProductsWithTheSamePrice() throws Exception {
        for (int i = 0; i < 8; i++) {
            product("Same " + i, "Same", "", 100_000, school, 1);
        }

        List<String> all = new ArrayList<>();
        for (int page = 0; page < 3; page++) {
            all.addAll(names("brand", "Same", "sortBy", "price", "size", "3", "page", String.valueOf(page)));
        }

        // cùng giá thì xếp theo id giảm dần (mới nhất trước)
        assertThat(all).containsExactly("Same 7", "Same 6", "Same 5", "Same 4", "Same 3", "Same 2", "Same 1", "Same 0");
        search("brand", "Same", "size", "3", "page", "2")
                .andExpect(jsonPath("$.totalElements").value(8))
                .andExpect(jsonPath("$.totalPages").value(3))
                .andExpect(jsonPath("$.content.length()").value(2));
    }

    @Test
    void invalidParametersReturnBadRequest() throws Exception {
        search("minPrice", "500", "maxPrice", "100").andExpect(status().isBadRequest());
        search("page", "-1").andExpect(status().isBadRequest());
        search("page", "2000000000").andExpect(status().isBadRequest());
        search("size", "0").andExpect(status().isBadRequest());
        search("size", "101").andExpect(status().isBadRequest());
        search("categoryId", "abc").andExpect(status().isBadRequest());
    }

    @Test
    void showsOneProductWithCategoryAndStock() throws Exception {
        long id = jdbc.queryForObject("select id from products where name = 'Áo dài đỏ'", Long.class);

        mvc.perform(get("/api/v1/products/" + id)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(id))
                .andExpect(jsonPath("$.data.name").value("Áo dài đỏ"))
                .andExpect(jsonPath("$.data.price").value(2_000_000))
                .andExpect(jsonPath("$.data.categoryDTO.id").value(wedding))
                .andExpect(jsonPath("$.data.categoryDTO.name").value("Cưới"))
                .andExpect(jsonPath("$.data.inventoryDTO.quantity").value(3));

        jdbc.update("delete from inventory where product_id = ?", id);
        mvc.perform(get("/api/v1/products/" + id)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.inventoryDTO").isEmpty());
    }

    @Test
    void unknownProductReturnsNotFound() throws Exception {
        mvc.perform(get("/api/v1/products/999999999")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Product not found"));
        mvc.perform(get("/api/v1/products/abc")).andExpect(status().isBadRequest());
    }

    @Test
    void listsCategoriesAndBrandsForFilters() throws Exception {
        category("Chưa có sản phẩm");

        mvc.perform(get("/api/v1/categories")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].categoryName", contains("Chưa có sản phẩm", "Cưới", "Học sinh")))
                .andExpect(jsonPath("$.data[1].categoryId").value(wedding));
        mvc.perform(get("/api/v1/products/brands")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data", contains("Thái Tuấn", "Việt Tiến")));
    }

    @Test
    void onlyReadingIsPublic() throws Exception {
        mvc.perform(post("/api/v1/products/search")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/products")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/categories")).andExpect(status().isUnauthorized());
    }

    // ---------------------------------------------------------------- helpers

    private long category(String name) {
        jdbc.update("insert into category(category_name) values (?)", name);
        return jdbc.queryForObject("select category_id from category where category_name = ?", Long.class, name);
    }

    private void product(String name, String brand, String description, long price, long categoryId, int quantity) {
        LocalDateTime createdAt = LocalDateTime.of(2026, 1, 1, 0, 0).plusDays(day++);
        jdbc.update("insert into products(name, brand, description, image, price, category_id, created_at, updated_at) "
                + "values (?, ?, ?, 'img', ?, ?, ?, ?)", name, brand, description, price, categoryId, createdAt, createdAt);
        jdbc.update("insert into inventory(quantity, product_id) select ?, id from products where name = ?",
                quantity, name);
    }

    private ResultActions search(String... params) throws Exception {
        MockHttpServletRequestBuilder request = get("/api/v1/products/search");
        for (int i = 0; i < params.length; i += 2) {
            request.param(params[i], params[i + 1]);
        }
        return mvc.perform(request);
    }

    private List<String> names(String... params) throws Exception {
        String body = search(params).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        List<String> names = new ArrayList<>();
        for (JsonNode product : json.readTree(body).get("content")) {
            names.add(product.get("name").asText());
        }
        return names;
    }
}
