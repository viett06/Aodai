package com.viet.aodai.cart;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.viet.aodai.auth.domain.security.JwtTokenProvider;
import com.viet.aodai.user.domain.entity.User;
import com.viet.aodai.user.domain.enumeration.UserRole;
import com.viet.aodai.user.domain.enumeration.UserStatus;
import com.viet.aodai.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Giỏ hàng qua HTTP với JWT thật, tới lúc đặt đơn COD. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CartApiTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired UserRepository users;
    @Autowired JwtTokenProvider tokens;

    private String alice;
    private String bob;
    private long red;   // 500.000đ, kho 10
    private long blue;  // 300.000đ, kho 30

    @BeforeEach
    void setUp() {
        for (String table : List.of("order_history", "order_items", "payments", "shipments", "orders",
                "cart_items", "carts", "inventory", "products", "category", "users")) {
            jdbc.update("delete from " + table);
        }
        alice = token("alice");
        bob = token("bob");
        jdbc.update("insert into category(category_name) values ('Ao dai')");
        red = product("Red", 500_000, 10);
        blue = product("Blue", 300_000, 30);
    }

    @Test
    void newUserHasEmptyCart() throws Exception {
        send(get("/api/v1/cart"), alice, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items").isEmpty())
                .andExpect(jsonPath("$.data.totalQuantity").value(0))
                .andExpect(jsonPath("$.data.totalAmount").value(0));
        send(delete("/api/v1/cart/items/" + red), alice, null).andExpect(status().isOk());
        send(delete("/api/v1/cart"), alice, null).andExpect(status().isOk());

        assertThat(count("carts")).isZero(); // chỉ xem thì không tạo giỏ
    }

    @Test
    void addingTheSameProductIncreasesItsQuantity() throws Exception {
        add(alice, red, 2).andExpect(status().isOk());
        add(alice, blue, 1).andExpect(status().isOk());

        add(alice, red, 1).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(2))
                .andExpect(jsonPath("$.data.items[0].productId").value(red))
                .andExpect(jsonPath("$.data.items[0].productName").value("Red"))
                .andExpect(jsonPath("$.data.items[0].quantity").value(3))
                .andExpect(jsonPath("$.data.items[0].unitPrice").value(500_000))
                .andExpect(jsonPath("$.data.items[0].totalPrice").value(1_500_000))
                .andExpect(jsonPath("$.data.items[0].stockQuantity").value(10))
                .andExpect(jsonPath("$.data.items[0].available").value(true))
                .andExpect(jsonPath("$.data.totalQuantity").value(4))
                .andExpect(jsonPath("$.data.totalAmount").value(1_800_000));
        assertThat(stock(red)).isEqualTo(10); // thêm vào giỏ không trừ kho
    }

    @Test
    void quantityCanBeChangedAndItemsRemoved() throws Exception {
        add(alice, red, 2);
        add(alice, blue, 1);

        update(alice, red, 5).andExpect(status().isOk()).andExpect(jsonPath("$.data.totalAmount").value(2_800_000));
        send(delete("/api/v1/cart/items/" + red), alice, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(1))
                .andExpect(jsonPath("$.data.totalAmount").value(300_000));
        send(delete("/api/v1/cart"), alice, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items").isEmpty());

        assertThat(count("cart_items")).isZero();
    }

    @Test
    void invalidQuantitiesAreRejected() throws Exception {
        add(alice, red, 0).andExpect(status().isBadRequest());
        add(alice, blue, 21).andExpect(status().isBadRequest());
        add(alice, red, null).andExpect(status().isBadRequest());
        add(alice, 999_999, 1).andExpect(status().isBadRequest());
        update(alice, red, 1).andExpect(status().isBadRequest()); // chưa có giỏ

        add(alice, blue, 15).andExpect(status().isOk());
        add(alice, blue, 6).andExpect(status().isBadRequest()); // cộng dồn vượt 20
        update(alice, blue, 0).andExpect(status().isBadRequest());
        update(alice, red, 1).andExpect(status().isBadRequest()); // không có trong giỏ
        add(alice, red, 11).andExpect(status().isConflict())
                .andExpect(jsonPath("$.inventoryQuantity").value(10));

        send(get("/api/v1/cart"), alice, null)
                .andExpect(jsonPath("$.data.items.length()").value(1))
                .andExpect(jsonPath("$.data.totalQuantity").value(15));
    }

    @Test
    void checkoutChargesExactlyWhatTheCartShows() throws Exception {
        add(alice, red, 2);
        add(alice, blue, 1);
        jdbc.update("update products set price = 600000 where id = ?", red); // đổi giá sau khi thêm vào giỏ

        send(get("/api/v1/cart"), alice, null).andExpect(jsonPath("$.data.totalAmount").value(1_500_000));
        checkout(alice).andExpect(status().isCreated()).andExpect(jsonPath("$.data.totalAmount").value(1_500_000));

        send(get("/api/v1/cart"), alice, null).andExpect(jsonPath("$.data.items").isEmpty());
        assertThat(stock(red)).isEqualTo(8);
        add(alice, red, 1).andExpect(status().isOk()); // giỏ dùng tiếp được sau khi đặt hàng
    }

    @Test
    void cartWarnsWhenStockRunsOut() throws Exception {
        add(alice, red, 5);
        jdbc.update("update inventory set quantity = 3 where product_id = ?", red);

        send(get("/api/v1/cart"), alice, null)
                .andExpect(jsonPath("$.data.items[0].available").value(false))
                .andExpect(jsonPath("$.data.items[0].stockQuantity").value(3));
        checkout(alice).andExpect(status().isConflict());

        update(alice, red, 3).andExpect(status().isOk()).andExpect(jsonPath("$.data.items[0].available").value(true));
        checkout(alice).andExpect(status().isCreated());
    }

    @Test
    void ordersOver100MillionAreAccepted() throws Exception {
        long wedding = product("Wedding", 60_000_000, 20);
        add(alice, wedding, 20).andExpect(status().isOk());

        checkout(alice).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.totalAmount").value(1_200_000_000))
                .andExpect(jsonPath("$.data.paymentResponse.amount").value(1_200_000_000));
    }

    @Test
    void eachUserSeesOnlyTheirOwnCart() throws Exception {
        add(alice, red, 2);

        send(get("/api/v1/cart"), bob, null).andExpect(jsonPath("$.data.items").isEmpty());
        send(delete("/api/v1/cart/items/" + red), bob, null).andExpect(status().isOk());

        send(get("/api/v1/cart"), alice, null).andExpect(jsonPath("$.data.totalQuantity").value(2));
        mvc.perform(get("/api/v1/cart")).andExpect(status().isUnauthorized());
    }

    @Test
    void concurrentFirstAddsShareOneCart() throws Exception {
        int threads = 6;
        CyclicBarrier start = new CyclicBarrier(threads);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<Integer>> results = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                results.add(pool.submit(() -> {
                    start.await();
                    return add(alice, red, 1).andReturn().getResponse().getStatus();
                }));
            }
            for (Future<Integer> result : results) {
                assertThat(result.get()).isEqualTo(200);
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(count("carts")).isEqualTo(1);
        assertThat(jdbc.queryForList("select quantity from cart_items", Integer.class)).containsExactly(threads);
    }

    // ---------------------------------------------------------------- helpers

    private String token(String name) {
        User user = new User();
        user.setUsername(name);
        user.setEmail(name + "@example.com");
        user.setPasswordHash("not-used");
        user.setRole(UserRole.CUSTOMER);
        user.setStatus(UserStatus.ACTIVE);
        return tokens.generateAccessToken(users.save(user));
    }

    private long product(String name, long price, int quantity) {
        jdbc.update("insert into products(name, brand, image, price, category_id) "
                + "select ?, 'Viet', 'img', ?, category_id from category", name, price);
        long id = jdbc.queryForObject("select id from products where name = ?", Long.class, name);
        jdbc.update("insert into inventory(quantity, product_id) values (?, ?)", quantity, id);
        return id;
    }

    private ResultActions add(String token, long productId, Integer quantity) throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("productId", productId);
        body.put("quantity", quantity);
        return send(post("/api/v1/cart/items"), token, body);
    }

    private ResultActions update(String token, long productId, int quantity) throws Exception {
        return send(patch("/api/v1/cart/items/" + productId), token, Map.of("quantity", quantity));
    }

    private ResultActions checkout(String token) throws Exception {
        return send(post("/api/v1/orders/from-cart"), token,
                Map.of("recipientName", "Lan", "recipientPhone", "0912345678", "shippingAddress", "Ha Noi", "paymentMethod", "COD"));
    }

    private ResultActions send(MockHttpServletRequestBuilder request, String token, Object body) throws Exception {
        request.header("Authorization", "Bearer " + token);
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        }
        return mvc.perform(request);
    }

    private int stock(long productId) {
        return jdbc.queryForObject("select quantity from inventory where product_id = ?", Integer.class, productId);
    }

    private int count(String table) {
        return jdbc.queryForObject("select count(*) from " + table, Integer.class);
    }
}
