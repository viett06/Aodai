package com.viet.aodai.shipment;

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
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Vận chuyển qua HTTP: báo phí, cộng phí vào đơn, nhập mã vận đơn, giao xong.
 * Bảng phí của profile test: tiêu chuẩn 30.000đ, nhanh 50.000đ, miễn phí tiêu chuẩn từ 500.000đ.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ShippingFlowTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired UserRepository users;
    @Autowired JwtTokenProvider tokens;

    private String customer;
    private String admin;
    private long honey; // 200.000đ, kho 20

    @BeforeEach
    void setUp() {
        for (String table : List.of("order_history", "order_items", "payments", "shipments", "orders",
                "cart_items", "carts", "inventory", "products", "category", "users")) {
            jdbc.update("delete from " + table);
        }
        customer = token("alice", UserRole.CUSTOMER);
        admin = token("admin", UserRole.ADMIN);
        jdbc.update("insert into category(category_name) values ('Mat ong')");
        jdbc.update("insert into products(name, brand, image, price, category_id) "
                + "select 'Honey', 'Viet', 'img', 200000, category_id from category");
        honey = jdbc.queryForObject("select id from products", Long.class);
        jdbc.update("insert into inventory(quantity, product_id) values (20, ?)", honey);
    }

    @Test
    void feesAreQuotedWithoutLogin() throws Exception {
        options("499999").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].method").value("STANDARD"))
                .andExpect(jsonPath("$.data[0].fee").value(30_000))
                .andExpect(jsonPath("$.data[0].minDays").value(3))
                .andExpect(jsonPath("$.data[0].maxDays").value(5))
                .andExpect(jsonPath("$.data[0].freeFrom").value(500_000))
                .andExpect(jsonPath("$.data[1].method").value("EXPRESS"))
                .andExpect(jsonPath("$.data[1].fee").value(50_000))
                .andExpect(jsonPath("$.data[1].freeFrom").isEmpty());
        options("500000").andExpect(jsonPath("$.data[0].fee").value(0))
                .andExpect(jsonPath("$.data[1].fee").value(50_000)); // giao nhanh luôn tính phí

        options("-1").andExpect(status().isBadRequest());
        options("abc").andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/shipping/options")).andExpect(status().isBadRequest());
    }

    @Test
    void feeIsAddedToOrderAndPayment() throws Exception {
        JsonNode order = data(order(Map.of("quantity", 2)).andExpect(status().isCreated()));

        assertThat(order.get("subtotal").asLong()).isEqualTo(400_000);
        assertThat(order.get("totalAmount").asLong()).isEqualTo(430_000);
        assertThat(order.at("/paymentResponse/amount").asLong()).isEqualTo(430_000);
        JsonNode shipment = order.get("shipmentResponse");
        assertThat(shipment.get("shippingMethod").asText()).isEqualTo("STANDARD"); // không chọn thì giao tiêu chuẩn
        assertThat(shipment.get("shippingCost").asLong()).isEqualTo(30_000);
        assertThat(shipment.get("status").asText()).isEqualTo("PENDING");
        assertThat(shipment.get("recipientName").asText()).isEqualTo("Lan");
        assertThat(shipment.get("recipientPhone").asText()).isEqualTo("0912 345 678");
        assertThat(shipment.get("trackingNumber").isNull()).isTrue();
        assertThat(shipment.get("estimatedDelivery").asText()).isEqualTo(LocalDate.now().plusDays(5).toString());

        order(Map.of("quantity", 3)).andExpect(jsonPath("$.data.totalAmount").value(600_000))
                .andExpect(jsonPath("$.data.shipmentResponse.shippingCost").value(0));
        order(Map.of("quantity", 3, "shippingMethod", "EXPRESS"))
                .andExpect(jsonPath("$.data.totalAmount").value(650_000));
    }

    @Test
    void cartOrderAndReorderKeepShippingChoice() throws Exception {
        send(post("/api/v1/cart/items"), customer, Map.of("productId", honey, "quantity", 1)).andExpect(status().isOk());
        long orderId = data(send(post("/api/v1/orders/from-cart"), customer, Map.of("recipientName", "Lan",
                "recipientPhone", "0912345678", "shippingAddress", "Ha Noi", "shippingMethod", "EXPRESS",
                "paymentMethod", "COD")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.totalAmount").value(250_000))).get("orderId").asLong();

        send(post("/api/v1/orders/" + orderId + "/reorder").param("paymentMethod", "COD"), customer, null)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.totalAmount").value(250_000))
                .andExpect(jsonPath("$.data.shipmentResponse.shippingMethod").value("EXPRESS"))
                .andExpect(jsonPath("$.data.shipmentResponse.recipientName").value("Lan"))
                .andExpect(jsonPath("$.data.shipmentResponse.status").value("PENDING"));
    }

    @Test
    void recipientIsRequired() throws Exception {
        order(Map.of("recipientName", " ")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.recipientName").isNotEmpty());
        order(Map.of("recipientPhone", "gọi sau")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.recipientPhone").isNotEmpty());
        order(Map.of("shippingMethod", "DRONE")).andExpect(status().isBadRequest());

        assertThat(jdbc.queryForObject("select count(*) from orders", Integer.class)).isZero();
    }

    @Test
    void customerFollowsParcelUntilDelivered() throws Exception {
        long orderId = placeOrder();
        changeStatus(orderId, "PROCESSING_FINISH");
        shipmentOf(orderId, "status", "PROCESSING");

        updateShipment(admin, orderId, "GHN", "GHN123", "2027-01-05").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.trackingNumber").value("GHN123"));
        changeStatus(orderId, "SHIPPED");
        shipmentOf(orderId, "status", "IN_TRANSIT");
        shipmentOf(orderId, "carrier", "GHN");
        shipmentOf(orderId, "trackingNumber", "GHN123");
        shipmentOf(orderId, "estimatedDelivery", "2027-01-05");
        shipmentOf(orderId, "actualDelivery", null);

        changeStatus(orderId, "DELIVERED");
        shipmentOf(orderId, "status", "DELIVERED");
        shipmentOf(orderId, "actualDelivery", LocalDate.now().toString());
        updateShipment(admin, orderId, "GHN", "GHN999", null).andExpect(status().isConflict());
        shipmentOf(orderId, "trackingNumber", "GHN123");
    }

    // Shop thu tiền COD sau ngày giao: ngày giao không được đổi theo ngày thu tiền
    @Test
    void collectingCashLaterKeepsDeliveryDate() throws Exception {
        long orderId = placeOrder();
        for (String next : List.of("PROCESSING_FINISH", "SHIPPED", "DELIVERED")) {
            changeStatus(orderId, next);
        }
        jdbc.update("update shipments set actual_delivery = DATE '2026-01-02'");

        long paymentId = jdbc.queryForObject("select id from payments", Long.class);
        send(post("/api/payment/" + paymentId + "/confirm-manual"), admin, null).andExpect(status().isOk());

        shipmentOf(orderId, "actualDelivery", "2026-01-02");
    }

    @Test
    void cancelledOrderCancelsShipment() throws Exception {
        long orderId = placeOrder();
        send(patch("/api/v1/orders/" + orderId + "/cancel"), customer, null).andExpect(status().isOk());

        shipmentOf(orderId, "status", "CANCELLED");
        updateShipment(admin, orderId, "GHN", "GHN123", null).andExpect(status().isConflict());
    }

    @Test
    void onlyAdminCanEditShipment() throws Exception {
        long orderId = placeOrder();

        updateShipment(customer, orderId, "GHN", "GHN123", null).andExpect(status().isForbidden());
        updateShipment(admin, orderId, "GHN", "x".repeat(51), null).andExpect(status().isBadRequest());
        updateShipment(admin, orderId + 1, "GHN", "GHN123", null).andExpect(status().isNotFound());

        shipmentOf(orderId, "trackingNumber", null);
    }

    // ---------------------------------------------------------------- helpers

    private String token(String name, UserRole role) {
        User user = new User();
        user.setUsername(name);
        user.setEmail(name + "@example.com");
        user.setPasswordHash("not-used");
        user.setRole(role);
        user.setStatus(UserStatus.ACTIVE);
        return tokens.generateAccessToken(users.save(user));
    }

    private ResultActions options(String subtotal) throws Exception {
        return mvc.perform(get("/api/v1/shipping/options").param("subtotal", subtotal));
    }

    private ResultActions order(Map<String, Object> overrides) throws Exception {
        Map<String, Object> body = new HashMap<>(Map.of("productId", honey, "quantity", 1, "recipientName", "Lan",
                "recipientPhone", "0912 345 678", "shippingAddress", "Ha Noi", "paymentMethod", "COD"));
        body.putAll(overrides);
        return send(post("/api/v1/orders/direct"), customer, body);
    }

    private long placeOrder() throws Exception {
        return data(order(Map.of()).andExpect(status().isCreated())).get("orderId").asLong();
    }

    private void changeStatus(long orderId, String orderStatus) throws Exception {
        send(patch("/api/v1/orders/" + orderId + "/confirm")
                .param("orderStatus", orderStatus).param("paymentStatus", "PENDING"), admin, null)
                .andExpect(status().isOk());
    }

    private ResultActions updateShipment(String token, long orderId, String carrier, String trackingNumber,
                                         String estimatedDelivery) throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("carrier", carrier);
        body.put("trackingNumber", trackingNumber);
        body.put("estimatedDelivery", estimatedDelivery);
        return send(put("/api/v1/admin/orders/" + orderId + "/shipment"), token, body);
    }

    // Đúng như khách nhìn thấy trong đơn của mình
    private void shipmentOf(long orderId, String field, String expected) throws Exception {
        JsonNode value = data(send(get("/api/v1/orders/" + orderId), customer, null).andExpect(status().isOk()))
                .at("/shipmentResponse/" + field);
        assertThat(value.isNull() ? null : value.asText()).isEqualTo(expected);
    }

    private ResultActions send(MockHttpServletRequestBuilder request, String token, Object body) throws Exception {
        request.header("Authorization", "Bearer " + token);
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        }
        return mvc.perform(request);
    }

    private JsonNode data(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString()).get("data");
    }
}
