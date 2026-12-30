package com.viet.aodai.order;

import com.fasterxml.jackson.databind.JsonNode;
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
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Vòng đời đơn COD qua HTTP với JWT thật: đặt hàng, xác nhận, giao, thu tiền, hủy. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CodOrderFlowTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired UserRepository users;
    @Autowired JwtTokenProvider tokens;

    private User alice;
    private String aliceToken;
    private String bobToken;
    private String adminToken;
    private long redDress;   // 500.000đ, kho 5
    private long blueDress;  // 300.000đ, kho 1

    @BeforeEach
    void setUp() {
        for (String table : List.of("order_history", "order_items", "payments", "shipments", "orders",
                "cart_items", "carts", "inventory", "products", "category", "users")) {
            jdbc.update("delete from " + table);
        }
        alice = user("alice", UserRole.CUSTOMER);
        aliceToken = tokens.generateAccessToken(alice);
        bobToken = tokens.generateAccessToken(user("bob", UserRole.CUSTOMER));
        adminToken = tokens.generateAccessToken(user("admin", UserRole.ADMIN));

        jdbc.update("insert into category(category_name) values ('Ao dai')");
        redDress = product("Red", 500_000, 5);
        blueDress = product("Blue", 300_000, 1);
    }

    // ---------------------------------------------------------------- đặt hàng

    @Test
    void directOrderTakesStockAndCreatesPendingPayment() throws Exception {
        orderNow(aliceToken, redDress, 2)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("PENDING"))
                .andExpect(jsonPath("$.data.totalAmount").value(1_000_000))
                .andExpect(jsonPath("$.data.items[0].quantity").value(2))
                .andExpect(jsonPath("$.data.paymentResponse.paymentMethod").value("COD"))
                .andExpect(jsonPath("$.data.paymentResponse.status").value("PENDING"))
                .andExpect(jsonPath("$.data.paymentResponse.amount").value(1_000_000));

        assertThat(stock(redDress)).isEqualTo(3);
        assertThat(count("order_items")).isEqualTo(1);
    }

    @Test
    void cartOrderChargesCurrentPriceAndEmptiesCart() throws Exception {
        // giá trong giỏ là giá cũ, khác giá hiện tại
        cart(alice, Map.of(redDress, 2, blueDress, 1), 1_000);

        JsonNode order = data(checkoutCart(aliceToken).andExpect(status().isCreated()));

        BigDecimal itemsTotal = BigDecimal.ZERO;
        for (JsonNode item : order.get("items")) {
            itemsTotal = itemsTotal.add(item.get("totalPrice").decimalValue());
        }
        assertThat(order.get("totalAmount").decimalValue()).isEqualByComparingTo("1300000");
        assertThat(itemsTotal).isEqualByComparingTo("1300000");
        assertThat(count("cart_items")).isZero();
        checkoutCart(aliceToken).andExpect(status().isBadRequest());
    }

    @Test
    void nothingIsSavedWhenOneItemIsOutOfStock() throws Exception {
        cart(alice, Map.of(redDress, 2, blueDress, 2), 1_000);

        checkoutCart(aliceToken).andExpect(status().isConflict())
                .andExpect(jsonPath("$.inventoryQuantity").value(1))
                .andExpect(jsonPath("$.itemQuantity").value(2));

        assertThat(stock(redDress)).isEqualTo(5);
        assertThat(count("orders")).isZero();
        assertThat(count("cart_items")).isEqualTo(2);
    }

    @Test
    void invalidOrdersAreRejected() throws Exception {
        send(post("/api/v1/orders/direct"), aliceToken,
                Map.of("productId", redDress, "recipientName", "Lan", "recipientPhone", "0912345678", "shippingAddress", "Ha Noi", "paymentMethod", "COD"))
                .andExpect(status().isBadRequest());
        send(post("/api/v1/orders/direct"), aliceToken, Map.of("productId", redDress, "quantity", 1,
                "recipientName", "Lan", "recipientPhone", "0912345678", "shippingAddress", "Ha Noi", "paymentMethod", "PAYPAL"))
                .andExpect(status().isBadRequest());

        assertThat(count("orders")).isZero();
        assertThat(stock(redDress)).isEqualTo(5);
    }

    // Cổng thanh toán chưa có key (cấu hình của profile test) thì không được tạo đơn rồi giữ kho
    @Test
    void unconfiguredGatewaysAreRejected() throws Exception {
        for (String method : List.of("VNPAY", "MOMO", "BANK_TRANSFER")) {
            send(post("/api/v1/orders/direct"), aliceToken, Map.of("productId", redDress, "quantity", 1,
                    "recipientName", "Lan", "recipientPhone", "0912345678", "shippingAddress", "Ha Noi", "paymentMethod", method))
                    .andExpect(status().isServiceUnavailable());
        }

        assertThat(count("orders")).isZero();
        assertThat(stock(redDress)).isEqualTo(5);
    }

    @Test
    void onlyOwnerCanReorder() throws Exception {
        long orderId = placeOrder(aliceToken, redDress, 1);

        reorder(bobToken, orderId).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data").doesNotExist());
        reorder(aliceToken, orderId).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.orderType").value("REORDER"))
                .andExpect(jsonPath("$.data.totalAmount").value(500_000));

        assertThat(stock(redDress)).isEqualTo(3);
    }

    // ---------------------------------------------------------------- cùng lúc

    @Test
    void concurrentOrdersNeverOversell() throws Exception {
        List<Integer> statuses = statuses(inParallel(10, () -> orderNow(aliceToken, redDress, 1)));

        assertThat(Collections.frequency(statuses, 201)).isEqualTo(5);
        assertThat(Collections.frequency(statuses, 409)).isEqualTo(5);
        assertThat(stock(redDress)).isZero();
        assertThat(count("orders")).isEqualTo(5);
    }

    @Test
    void doubleClickOnCheckoutCreatesOneOrder() throws Exception {
        cart(alice, Map.of(redDress, 1), 1_000);

        List<MockHttpServletResponse> responses = inParallel(4, () -> checkoutCart(aliceToken));

        assertThat(Collections.frequency(statuses(responses), 201)).isEqualTo(1);
        for (MockHttpServletResponse response : responses) {
            if (response.getStatus() != 201) {
                assertThat(response.getContentAsString()).contains("Cart is empty");
            }
        }
        assertThat(stock(redDress)).isEqualTo(4);
    }

    @Test
    void concurrentCancelsReturnStockOnce() throws Exception {
        long orderId = placeOrder(aliceToken, redDress, 2);

        List<Integer> statuses = statuses(inParallel(4, () -> cancel(aliceToken, orderId)));

        assertThat(Collections.frequency(statuses, 200)).isEqualTo(1);
        assertThat(stock(redDress)).isEqualTo(5);
    }

    // ---------------------------------------------------------------- xác nhận, giao, thu tiền

    @Test
    void adminConfirmsShipsAndCollectsCash() throws Exception {
        long orderId = placeOrder(aliceToken, redDress, 1);

        changeStatus(adminToken, orderId, "PROCESSING_FINISH", "PENDING").andExpect(status().isOk());
        assertThat(payment(orderId)).containsEntry("status", "PENDING").containsEntry("payment_date", null);

        changeStatus(adminToken, orderId, "SHIPPED", "PENDING").andExpect(status().isOk());
        changeStatus(adminToken, orderId, "DELIVERED", "COMPLETED").andExpect(status().isOk());

        assertThat(order(orderId)).containsEntry("status", "DELIVERED");
        assertThat(payment(orderId)).containsEntry("status", "COMPLETED");
        assertThat(payment(orderId).get("payment_date")).isNotNull();
        changeStatus(adminToken, orderId, "CANCELLED", "PENDING").andExpect(status().isConflict());
    }

    @Test
    void statusCannotSkipSteps() throws Exception {
        long orderId = placeOrder(aliceToken, redDress, 1);

        changeStatus(adminToken, orderId, "DELIVERED", "COMPLETED").andExpect(status().isConflict());

        assertThat(order(orderId)).containsEntry("status", "PENDING");
        assertThat(payment(orderId)).containsEntry("status", "PENDING");
    }

    @Test
    void customerCannotConfirmOrders() throws Exception {
        long orderId = placeOrder(aliceToken, redDress, 1);

        changeStatus(aliceToken, orderId, "PROCESSING_FINISH", "COMPLETED").andExpect(status().isForbidden());
        send(post("/api/payment/" + paymentId(orderId) + "/confirm-manual"), aliceToken, null)
                .andExpect(status().isForbidden());
    }

    @Test
    void cancelledOrderCannotBeMarkedAsPaid() throws Exception {
        long orderId = placeOrder(aliceToken, redDress, 1);
        cancel(aliceToken, orderId).andExpect(status().isOk());

        send(post("/api/payment/" + paymentId(orderId) + "/confirm-manual"), adminToken, null)
                .andExpect(status().isConflict());

        assertThat(payment(orderId)).containsEntry("status", "CANCELED");
    }

    // ---------------------------------------------------------------- xem đơn

    @Test
    void customerSeesOnlyOwnOrdersNewestFirst() throws Exception {
        long first = placeOrder(aliceToken, redDress, 1);
        long second = placeOrder(aliceToken, blueDress, 1);
        long third = placeOrder(aliceToken, redDress, 2);
        placeOrder(bobToken, redDress, 1);

        orders(aliceToken, "0", "2").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(3))
                .andExpect(jsonPath("$.data.totalPages").value(2))
                .andExpect(jsonPath("$.data.content.length()").value(2))
                .andExpect(jsonPath("$.data.content[0].orderId").value(third))
                .andExpect(jsonPath("$.data.content[0].totalAmount").value(1_000_000))
                .andExpect(jsonPath("$.data.content[0].paymentResponse.status").value("PENDING"))
                .andExpect(jsonPath("$.data.content[1].orderId").value(second));
        orders(aliceToken, "1", "2").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content.length()").value(1))
                .andExpect(jsonPath("$.data.content[0].orderId").value(first));
        orders(adminToken, "0", "2").andExpect(jsonPath("$.data.totalElements").value(0));
    }

    @Test
    void orderShowsItemsAndEveryStatusChange() throws Exception {
        cart(alice, Map.of(redDress, 2, blueDress, 1), 1_000);
        long orderId = data(checkoutCart(aliceToken).andExpect(status().isCreated())).get("orderId").asLong();
        changeStatus(adminToken, orderId, "PROCESSING_FINISH", "PENDING").andExpect(status().isOk());
        changeStatus(adminToken, orderId, "SHIPPED", "COMPLETED").andExpect(status().isOk());

        JsonNode order = data(getOrder(aliceToken, orderId).andExpect(status().isOk()));

        assertThat(order.get("status").asText()).isEqualTo("SHIPPED");
        assertThat(order.get("shippingAddress").asText()).isEqualTo("Ha Noi");
        assertThat(order.at("/paymentResponse/status").asText()).isEqualTo("COMPLETED");
        assertThat(order.get("items").findValuesAsText("productName")).containsExactlyInAnyOrder("Red", "Blue");
        assertThat(order.get("history").findValuesAsText("newStatus"))
                .containsExactly("PENDING", "PROCESSING_FINISH", "SHIPPED");
    }

    @Test
    void ordersOfOthersLookLikeTheyDoNotExist() throws Exception {
        long orderId = placeOrder(aliceToken, redDress, 1);

        for (String token : List.of(bobToken, adminToken)) {
            getOrder(token, orderId).andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.message").value("Order not found"))
                    .andExpect(jsonPath("$.data").doesNotExist());
        }
        getOrder(aliceToken, orderId + 1).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Order not found"));
    }

    @Test
    void readingOrdersNeedsLoginAndValidPage() throws Exception {
        mvc.perform(get("/api/v1/orders")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/orders/1")).andExpect(status().isUnauthorized());

        orders(aliceToken, "-1", "20").andExpect(status().isBadRequest());
        orders(aliceToken, "0", "0").andExpect(status().isBadRequest());
        orders(aliceToken, "0", "101").andExpect(status().isBadRequest());
        orders(aliceToken, "2000000000", "20").andExpect(status().isBadRequest());
    }

    // ---------------------------------------------------------------- admin xem đơn

    @Test
    void adminFindsOrdersOfAllCustomers() throws Exception {
        long first = placeOrder(aliceToken, redDress, 1);
        long second = placeOrder(bobToken, redDress, 1);
        long third = placeOrder(aliceToken, blueDress, 1);
        changeStatus(adminToken, second, "PROCESSING_FINISH", "PENDING").andExpect(status().isOk());
        String firstNumber = jdbc.queryForObject("select order_number from orders where id = ?", String.class, first);

        assertThat(adminOrders()).containsExactly(third, second, first);
        assertThat(adminOrders("size", "2", "page", "1")).containsExactly(first);
        assertThat(adminOrders("status", "PENDING")).containsExactly(third, first);
        assertThat(adminOrders("status", "SHIPPED")).isEmpty();
        assertThat(adminOrders("keyword", " " + firstNumber.toLowerCase() + " ")).containsExactly(first);
        assertThat(adminOrders("keyword", "BOB@example")).containsExactly(second);
        assertThat(adminOrders("keyword", "alice", "status", "PENDING")).containsExactly(third, first);
        assertThat(adminOrders("keyword", "%")).isEmpty();
        assertThat(adminOrders("keyword", "_")).isEmpty();

        send(get("/api/v1/admin/orders").param("status", "PROCESSING_FINISH"), adminToken, null)
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.content[0].customer.username").value("bob"))
                .andExpect(jsonPath("$.data.content[0].customer.email").value("bob@example.com"))
                .andExpect(jsonPath("$.data.content[0].customer.passwordHash").doesNotExist())
                .andExpect(jsonPath("$.data.content[0].paymentResponse.paymentMethod").value("COD"));
        send(get("/api/v1/admin/orders").param("status", "LOST"), adminToken, null).andExpect(status().isBadRequest());
        send(get("/api/v1/admin/orders").param("size", "101"), adminToken, null).andExpect(status().isBadRequest());
    }

    @Test
    void adminOpensAnyOrderWithCustomerAndNotes() throws Exception {
        long orderId = data(send(post("/api/v1/orders/direct"), aliceToken, Map.of("productId", redDress, "quantity", 2,
                "recipientName", "Lan", "recipientPhone", "0912345678", "shippingAddress", "Ha Noi", "paymentMethod", "COD", "notes", "Giao buổi sáng"))
                .andExpect(status().isCreated())).get("orderId").asLong();

        send(get("/api/v1/admin/orders/" + orderId), adminToken, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.customer.username").value("alice"))
                .andExpect(jsonPath("$.data.notes").value("Giao buổi sáng"))
                .andExpect(jsonPath("$.data.items[0].quantity").value(2))
                .andExpect(jsonPath("$.data.history.length()").value(1));
        send(get("/api/v1/admin/orders/" + (orderId + 1)), adminToken, null).andExpect(status().isNotFound());
    }

    @Test
    void customersCannotUseAdminOrderPages() throws Exception {
        long orderId = placeOrder(aliceToken, redDress, 1);

        for (String url : List.of("/api/v1/admin/orders", "/api/v1/admin/orders/" + orderId)) {
            send(get(url), aliceToken, null).andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.data").doesNotExist());
            mvc.perform(get(url)).andExpect(status().isUnauthorized());
        }
    }

    // ---------------------------------------------------------------- hủy

    @Test
    void ownerCancelsPendingOrderAndStockIsReturned() throws Exception {
        long orderId = placeOrder(aliceToken, redDress, 2);

        cancel(bobToken, orderId).andExpect(status().isBadRequest());
        assertThat(stock(redDress)).isEqualTo(3);

        cancel(aliceToken, orderId).andExpect(status().isOk());

        assertThat(stock(redDress)).isEqualTo(5);
        assertThat(payment(orderId)).containsEntry("status", "CANCELED");
        assertThat(order(orderId)).containsEntry("status", "CANCELLED").containsEntry("cancelled_by", "USER");
        assertThat(order(orderId).get("cancel_date")).isNotNull();
        assertThat(jdbc.queryForObject("select old_status from order_history where order_id = ? "
                + "and new_status = 'CANCELLED'", String.class, orderId)).isEqualTo("PENDING");
    }

    @Test
    void adminCancelsRefusedDeliveryAndStockIsReturned() throws Exception {
        long orderId = placeOrder(aliceToken, redDress, 2);
        changeStatus(adminToken, orderId, "PROCESSING_FINISH", "PENDING").andExpect(status().isOk());
        cancel(aliceToken, orderId).andExpect(status().isConflict()); // khách chỉ hủy được khi còn PENDING
        changeStatus(adminToken, orderId, "SHIPPED", "PENDING").andExpect(status().isOk());

        changeStatus(adminToken, orderId, "CANCELLED", "PENDING").andExpect(status().isOk());

        assertThat(stock(redDress)).isEqualTo(5);
        assertThat(order(orderId)).containsEntry("status", "CANCELLED").containsEntry("cancelled_by", "ADMIN");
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

    private long product(String name, long price, int quantity) {
        jdbc.update("insert into products(name, brand, image, price, category_id) "
                + "select ?, 'Viet', 'img', ?, category_id from category", name, price);
        long id = jdbc.queryForObject("select id from products where name = ?", Long.class, name);
        jdbc.update("insert into inventory(quantity, product_id) values (?, ?)", quantity, id);
        return id;
    }

    private void cart(User owner, Map<Long, Integer> quantities, long oldPrice) {
        jdbc.update("insert into carts(user_id) values (?)", owner.getUserId());
        quantities.forEach((productId, quantity) -> jdbc.update(
                "insert into cart_items(cart_id, product_id, quantity, price) select id, ?, ?, ? from carts",
                productId, quantity, oldPrice));
    }

    private long placeOrder(String token, long productId, int quantity) throws Exception {
        return data(orderNow(token, productId, quantity).andExpect(status().isCreated())).get("orderId").asLong();
    }

    private ResultActions orderNow(String token, long productId, int quantity) throws Exception {
        return send(post("/api/v1/orders/direct"), token, Map.of("productId", productId, "quantity", quantity,
                "recipientName", "Lan", "recipientPhone", "0912345678", "shippingAddress", "Ha Noi", "paymentMethod", "COD"));
    }

    private ResultActions checkoutCart(String token) throws Exception {
        return send(post("/api/v1/orders/from-cart"), token,
                Map.of("recipientName", "Lan", "recipientPhone", "0912345678", "shippingAddress", "Ha Noi", "paymentMethod", "COD"));
    }

    private ResultActions reorder(String token, long orderId) throws Exception {
        return send(post("/api/v1/orders/" + orderId + "/reorder").param("paymentMethod", "COD"), token, null);
    }

    private ResultActions orders(String token, String page, String size) throws Exception {
        return send(get("/api/v1/orders").param("page", page).param("size", size), token, null);
    }

    private List<Long> adminOrders(String... params) throws Exception {
        MockHttpServletRequestBuilder request = get("/api/v1/admin/orders");
        for (int i = 0; i < params.length; i += 2) {
            request.param(params[i], params[i + 1]);
        }
        List<Long> ids = new ArrayList<>();
        for (JsonNode order : data(send(request, adminToken, null).andExpect(status().isOk())).get("content")) {
            ids.add(order.get("orderId").asLong());
        }
        return ids;
    }

    private ResultActions getOrder(String token, long orderId) throws Exception {
        return send(get("/api/v1/orders/" + orderId), token, null);
    }

    private ResultActions cancel(String token, long orderId) throws Exception {
        return send(patch("/api/v1/orders/" + orderId + "/cancel"), token, null);
    }

    private ResultActions changeStatus(String token, long orderId, String orderStatus, String paymentStatus)
            throws Exception {
        return send(patch("/api/v1/orders/" + orderId + "/confirm")
                .param("orderStatus", orderStatus).param("paymentStatus", paymentStatus), token, null);
    }

    private ResultActions send(MockHttpServletRequestBuilder request, String token, Object body) throws Exception {
        request.header("Authorization", "Bearer " + token);
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        }
        return mvc.perform(request);
    }

    private List<MockHttpServletResponse> inParallel(int threads, Callable<ResultActions> request) throws Exception {
        CyclicBarrier start = new CyclicBarrier(threads);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<MockHttpServletResponse>> results = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                results.add(pool.submit(() -> {
                    start.await();
                    return request.call().andReturn().getResponse();
                }));
            }
            List<MockHttpServletResponse> responses = new ArrayList<>();
            for (Future<MockHttpServletResponse> result : results) {
                responses.add(result.get());
            }
            return responses;
        } finally {
            pool.shutdownNow();
        }
    }

    private static List<Integer> statuses(List<MockHttpServletResponse> responses) {
        return responses.stream().map(MockHttpServletResponse::getStatus).toList();
    }

    private JsonNode data(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString()).get("data");
    }

    private int stock(long productId) {
        return jdbc.queryForObject("select quantity from inventory where product_id = ?", Integer.class, productId);
    }

    private int count(String table) {
        return jdbc.queryForObject("select count(*) from " + table, Integer.class);
    }

    private long paymentId(long orderId) {
        return jdbc.queryForObject("select id from payments where order_id = ?", Long.class, orderId);
    }

    private Map<String, Object> order(long orderId) {
        return jdbc.queryForMap("select status, cancelled_by, cancel_date from orders where id = ?", orderId);
    }

    private Map<String, Object> payment(long orderId) {
        return jdbc.queryForMap("select status, payment_date from payments where order_id = ?", orderId);
    }
}
