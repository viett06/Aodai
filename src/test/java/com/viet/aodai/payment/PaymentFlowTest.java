package com.viet.aodai.payment;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.viet.aodai.auth.domain.security.JwtTokenProvider;
import com.viet.aodai.payment.service.impl.PaymentExpiryJob;
import com.viet.aodai.user.domain.entity.User;
import com.viet.aodai.user.domain.enumeration.UserRole;
import com.viet.aodai.user.domain.enumeration.UserStatus;
import com.viet.aodai.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Thanh toán online qua HTTP: tạo link, cổng gọi webhook, hết hạn. Chữ ký trong test được tính lại
 * theo tài liệu của VNPay và MoMo, không dùng code của app. MoMo là server giả.
 */
@SpringBootTest(properties = {
        "payment.public-url=https://api.example.com",
        "payment.frontend-url=https://shop.example.com",
        "spring.vnpay.tmnCode=TESTCODE", "spring.vnpay.hashSecret=" + PaymentFlowTest.VNPAY_SECRET,
        "spring.momo.endpoint=" + PaymentFlowTest.MOMO_ENDPOINT, "spring.momo.partnerCode=PARTNER",
        "spring.momo.accessKey=ACCESS", "spring.momo.secretKey=" + PaymentFlowTest.MOMO_SECRET,
        "spring.vietqr.bankId=970415", "spring.vietqr.accountNo=113366668888",
        "spring.vietqr.accountName=NGUYEN VAN A"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PaymentFlowTest {
    static final String VNPAY_SECRET = "vnpay-secret-for-tests";
    static final String MOMO_SECRET = "momo-secret-for-tests";
    static final String MOMO_ENDPOINT = "https://momo.example.com/create";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired UserRepository users;
    @Autowired JwtTokenProvider tokens;
    @Autowired RestTemplate restTemplate;
    @Autowired PaymentExpiryJob expiryJob;

    private MockRestServiceServer momo;
    private String aliceToken;
    private String bobToken;
    private String adminToken;
    private long dress; // 500.000đ, kho 5

    @BeforeEach
    void setUp() {
        for (String table : List.of("order_history", "order_items", "payments", "shipments", "orders",
                "cart_items", "carts", "inventory", "products", "category", "users")) {
            jdbc.update("delete from " + table);
        }
        aliceToken = tokens.generateAccessToken(user("alice", UserRole.CUSTOMER));
        bobToken = tokens.generateAccessToken(user("bob", UserRole.CUSTOMER));
        adminToken = tokens.generateAccessToken(user("admin", UserRole.ADMIN));

        jdbc.update("insert into category(category_name) values ('Ao dai')");
        jdbc.update("insert into products(name, brand, image, price, category_id) "
                + "select 'Red', 'Viet', 'img', 500000, category_id from category");
        dress = jdbc.queryForObject("select id from products", Long.class);
        jdbc.update("insert into inventory(quantity, product_id) values (5, ?)", dress);

        momo = MockRestServiceServer.bindTo(restTemplate).build();
    }

    // ---------------------------------------------------------------- VNPay

    @Test
    void vnpayOrderReturnsSignedLink() throws Exception {
        JsonNode order = placeOrder("VNPAY", 2);

        String url = order.at("/paymentResponse/url").asText();
        assertThat(url).startsWith("https://sandbox.vnpayment.vn/paymentv2/vpcpay.html?");
        Map<String, String> params = query(url);
        assertThat(params)
                .containsEntry("vnp_TmnCode", "TESTCODE")
                .containsEntry("vnp_Amount", "100000000") // 1.000.000đ x 100
                .containsEntry("vnp_OrderInfo", "Thanh toan don hang " + order.get("orderNumber").asText())
                .containsEntry("vnp_ReturnUrl", "https://api.example.com/api/payment/return/vnpay")
                .containsEntry("vnp_IpAddr", "127.0.0.1");
        DateTimeFormatter format = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
        LocalDateTime created = LocalDateTime.parse(params.get("vnp_CreateDate"), format);
        LocalDateTime expires = LocalDateTime.parse(params.get("vnp_ExpireDate"), format);
        assertThat(Duration.between(created, expires)).isBetween(Duration.ofMinutes(14), Duration.ofMinutes(15));
        assertThat(params.remove("vnp_SecureHash")).isEqualTo(vnpaySignature(params));

        assertThat(order.get("status").asText()).isEqualTo("PENDING");
        assertThat(order.at("/paymentResponse/status").asText()).isEqualTo("PENDING");
        assertThat(stock()).isEqualTo(3);
    }

    @Test
    void vnpaySuccessConfirmsOrderOnce() throws Exception {
        JsonNode order = placeOrder("VNPAY", 1);
        Map<String, String> success = vnpayResult(order, "00", "111");

        vnpayWebhook(success).andExpect(jsonPath("$.RspCode").value("00"));
        vnpayWebhook(success).andExpect(jsonPath("$.RspCode").value("02"));

        assertOrder(order, "PROCESSING_FINISH", "COMPLETED");
        assertThat(payment(order)).containsEntry("transaction_id", "111");
        assertThat(payment(order).get("payment_date")).isNotNull();
        assertThat(history(order)).containsOnlyOnce("Payment completed via VNPAY");
        assertThat(stock()).isEqualTo(4);
    }

    @Test
    void vnpayWebhookRejectsForgedOrWrongData() throws Exception {
        JsonNode order = placeOrder("VNPAY", 1);

        Map<String, String> forged = vnpayResult(order, "24", "111");
        forged.put("vnp_ResponseCode", "00");
        forged.put("vnp_TransactionStatus", "00");
        vnpayWebhook(forged).andExpect(jsonPath("$.RspCode").value("97"));

        Map<String, String> unsigned = vnpayResult(order, "00", "111");
        unsigned.remove("vnp_SecureHash");
        vnpayWebhook(unsigned).andExpect(jsonPath("$.RspCode").value("97"));

        Map<String, String> cheap = vnpayResult(order, "00", "111");
        cheap.put("vnp_Amount", "100");
        vnpayWebhook(sign(cheap)).andExpect(jsonPath("$.RspCode").value("04"));

        for (String reference : List.of("999999999T00000000", "not-ours", "1")) {
            Map<String, String> unknown = vnpayResult(order, "00", "111");
            unknown.put("vnp_TxnRef", reference);
            vnpayWebhook(sign(unknown)).andExpect(jsonPath("$.RspCode").value("01"));
        }

        assertOrder(order, "PENDING", "PENDING");
    }

    @Test
    void vnpayFailureCancelsOrderAndReturnsStock() throws Exception {
        JsonNode order = placeOrder("VNPAY", 2);
        Map<String, String> failure = vnpayResult(order, "24", "0"); // khách bấm hủy

        vnpayWebhook(failure).andExpect(jsonPath("$.RspCode").value("00"));
        vnpayWebhook(failure).andExpect(jsonPath("$.RspCode").value("02"));

        assertOrder(order, "CANCELLED", "FAILED");
        assertThat(jdbc.queryForObject("select cancelled_by from orders where id = ?", String.class, id(order)))
                .isEqualTo("SYSTEM");
        assertThat(stock()).isEqualTo(5);
    }

    @Test
    void failureOfAnOldLinkDoesNotCancelOrder() throws Exception {
        JsonNode order = placeOrder("VNPAY", 1);
        Map<String, String> oldLinkExpired = vnpayResult(order, "11", "0");

        JsonNode retry = body(initiate(aliceToken, order).andExpect(status().isOk()));
        String newReference = query(retry.get("url").asText()).get("vnp_TxnRef");
        assertThat(newReference).isNotEqualTo(oldLinkExpired.get("vnp_TxnRef"));

        vnpayWebhook(oldLinkExpired).andExpect(jsonPath("$.RspCode").value("00"));
        assertOrder(order, "PENDING", "PENDING");

        Map<String, String> newLinkPaid = vnpayResult(order, "00", "222");
        newLinkPaid.put("vnp_TxnRef", newReference);
        vnpayWebhook(sign(newLinkPaid)).andExpect(jsonPath("$.RspCode").value("00"));
        assertOrder(order, "PROCESSING_FINISH", "COMPLETED");
    }

    @Test
    void moneyThatMustBeRefundedIsRecorded() throws Exception {
        JsonNode cancelled = placeOrder("VNPAY", 1);
        cancel(cancelled).andExpect(status().isOk());
        vnpayWebhook(vnpayResult(cancelled, "00", "111")).andExpect(jsonPath("$.RspCode").value("00"));

        assertOrder(cancelled, "CANCELLED", "COMPLETED");
        assertThat(history(cancelled)).contains("refund needed for transaction 111");
        assertThat(stock()).isEqualTo(5);

        JsonNode paidTwice = placeOrder("VNPAY", 1);
        vnpayWebhook(vnpayResult(paidTwice, "00", "222"));
        vnpayWebhook(vnpayResult(paidTwice, "00", "333"));

        assertOrder(paidTwice, "PROCESSING_FINISH", "COMPLETED");
        assertThat(payment(paidTwice)).containsEntry("transaction_id", "222");
        assertThat(history(paidTwice)).contains("refund needed for transaction 333");
    }

    @Test
    void returnPageOnlyShowsTheResult() throws Exception {
        JsonNode order = placeOrder("VNPAY", 1);
        Map<String, String> success = vnpayResult(order, "00", "111");

        request(get("/api/payment/return/vnpay"), success).andExpect(status().isFound())
                .andExpect(header().string("Location",
                        "https://shop.example.com/orders/" + id(order) + "?payment_status=completed"));
        success.put("vnp_Amount", "1");
        request(get("/api/payment/return/vnpay"), success).andExpect(status().isFound())
                .andExpect(header().string("Location", "https://shop.example.com/orders?payment_status=invalid"));

        assertOrder(order, "PENDING", "PENDING");
    }

    // ---------------------------------------------------------------- MoMo

    @Test
    void momoOrderIsPaidThroughWebhook() throws Exception {
        List<JsonNode> sent = momoAccepts();
        JsonNode order = placeOrder("MOMO", 1);

        assertThat(order.at("/paymentResponse/url").asText()).isEqualTo("https://momo.example.com/pay");
        JsonNode body = sent.get(0);
        assertThat(body.get("amount").isIntegralNumber()).isTrue();
        assertThat(body.get("signature").asText()).isEqualTo(hmac("HmacSHA256", MOMO_SECRET,
                "accessKey=ACCESS&amount=500000&extraData="
                        + "&ipnUrl=https://api.example.com/api/payment/webhook/momo"
                        + "&orderId=" + body.get("orderId").asText()
                        + "&orderInfo=Thanh toan don hang " + order.get("orderNumber").asText()
                        + "&partnerCode=PARTNER&redirectUrl=https://api.example.com/api/payment/return/momo"
                        + "&requestId=" + body.get("requestId").asText() + "&requestType=captureWallet"));

        Map<String, Object> forged = momoResult(body.get("orderId").asText(), 500_000, 1006);
        forged.put("resultCode", 0);
        momoWebhook(forged).andExpect(status().isBadRequest());
        momoWebhook(momoResult(body.get("orderId").asText(), 1_000, 0)).andExpect(status().isBadRequest());
        assertOrder(order, "PENDING", "PENDING");

        Map<String, Object> success = momoResult(body.get("orderId").asText(), 500_000, 0);
        momoWebhook(success).andExpect(status().isNoContent());
        momoWebhook(success).andExpect(status().isNoContent());
        assertOrder(order, "PROCESSING_FINISH", "COMPLETED");
        assertThat(payment(order)).containsEntry("transaction_id", "4088878653");
        assertThat(history(order)).doesNotContain("refund");
    }

    @Test
    void momoFailureCancelsOrder() throws Exception {
        List<JsonNode> sent = momoAccepts();
        JsonNode order = placeOrder("MOMO", 1);

        momoWebhook(momoResult(sent.get(0).get("orderId").asText(), 500_000, 1006)).andExpect(status().isNoContent());

        assertOrder(order, "CANCELLED", "FAILED");
        assertThat(stock()).isEqualTo(5);
    }

    @Test
    void orderSurvivesWhenMomoIsDown() throws Exception {
        momo.expect(requestTo(MOMO_ENDPOINT)).andRespond(withServerError());
        JsonNode order = placeOrder("MOMO", 1);
        assertThat(order.at("/paymentResponse/url").isNull()).isTrue();
        assertOrder(order, "PENDING", "PENDING");

        momo.reset();
        momo.expect(requestTo(MOMO_ENDPOINT)).andRespond(withSuccess(
                "{\"resultCode\":41,\"message\":\"rejected\"}", MediaType.APPLICATION_JSON));
        initiate(aliceToken, order).andExpect(status().isServiceUnavailable());

        momo.reset();
        momoAccepts();
        initiate(aliceToken, order).andExpect(status().isOk())
                .andExpect(jsonPath("$.url").value("https://momo.example.com/pay"));
    }

    @Test
    void waitingForMomoDoesNotLockStock() throws Exception {
        momo.expect(requestTo(MOMO_ENDPOINT)).andRespond(request -> {
            // MoMo chưa trả lời thì khách khác vẫn mua được cùng sản phẩm
            int status = CompletableFuture.supplyAsync(() -> {
                try {
                    return orderNow(bobToken, "COD", 1).andReturn().getResponse().getStatus();
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            }).orTimeout(5, TimeUnit.SECONDS).join();
            assertThat(status).isEqualTo(201);
            return withSuccess(MOMO_ACCEPTED, MediaType.APPLICATION_JSON).createResponse(request);
        });

        JsonNode order = placeOrder("MOMO", 1);

        assertThat(order.at("/paymentResponse/url").asText()).isEqualTo("https://momo.example.com/pay");
        assertThat(stock()).isEqualTo(3);
    }

    // ---------------------------------------------------------------- chuyển khoản

    @Test
    void bankTransferShowsQrAndWaitsForAdmin() throws Exception {
        JsonNode order = placeOrder("BANK_TRANSFER", 1);
        String orderNumber = order.get("orderNumber").asText();

        String url = order.at("/paymentResponse/url").asText();
        assertThat(url).startsWith("https://img.vietqr.io/image/970415-113366668888-compact2.svg?");
        assertThat(query(url)).containsEntry("amount", "500000").containsEntry("addInfo", orderNumber)
                .containsEntry("accountName", "NGUYEN VAN A");
        assertThat(order.at("/paymentResponse/noteContent").asText()).isEqualTo(orderNumber);
        assertThat(payment(order)).containsEntry("qr_url", url);
        getOrder(order).andExpect(jsonPath("$.data.paymentResponse.url").value(url)); // mở lại đơn vẫn thấy mã QR

        confirmManually(aliceToken, order).andExpect(status().isForbidden());
        confirmManually(adminToken, order).andExpect(status().isOk());
        getOrder(order).andExpect(jsonPath("$.data.paymentResponse.url").isEmpty());
        confirmManually(adminToken, order).andExpect(status().isConflict());
        assertOrder(order, "PROCESSING_FINISH", "COMPLETED");
    }

    // ---------------------------------------------------------------- lấy link mới, hết hạn

    @Test
    void onlyOwnerOfAnUnpaidOrderGetsANewLink() throws Exception {
        JsonNode order = placeOrder("VNPAY", 1);

        initiate(bobToken, order).andExpect(status().isBadRequest());
        confirmManually(adminToken, order).andExpect(status().isConflict()); // VNPay không xác nhận tay
        jdbc.update("update payments set created_at = ?", minutesAgo(16));
        initiate(aliceToken, order).andExpect(status().isConflict());

        jdbc.update("update payments set created_at = ?", minutesAgo(0));
        cancel(order).andExpect(status().isOk());
        initiate(aliceToken, order).andExpect(status().isConflict());
    }

    @Test
    void abandonedOnlineOrdersAreCancelled() throws Exception {
        JsonNode abandoned = placeOrder("VNPAY", 1);
        JsonNode beingReviewed = placeOrder("VNPAY", 1);
        vnpayWebhook(vnpayResult(beingReviewed, "07", "777")).andExpect(jsonPath("$.RspCode").value("00"));
        JsonNode cod = placeOrder("COD", 1);
        JsonNode transfer = placeOrder("BANK_TRANSFER", 1);
        jdbc.update("update payments set created_at = ?", minutesAgo(26));
        JsonNode recent = placeOrder("VNPAY", 1);
        jdbc.update("update payments set created_at = ? where order_id = ?", minutesAgo(24), id(recent));

        expiryJob.cancelUnpaidOrders();
        expiryJob.cancelUnpaidOrders();

        assertOrder(abandoned, "CANCELLED", "CANCELED");
        for (JsonNode kept : List.of(beingReviewed, cod, transfer, recent)) {
            assertOrder(kept, "PENDING", "PENDING");
        }
        assertThat(stock()).isEqualTo(1);
    }

    // ---------------------------------------------------------------- cùng lúc

    @Test
    void sameWebhookSentManyTimesIsProcessedOnce() throws Exception {
        JsonNode order = placeOrder("VNPAY", 1);
        Map<String, String> success = vnpayResult(order, "00", "111");

        List<String> codes = inParallel(Collections.nCopies(8, () -> rspCode(success)));

        assertThat(Collections.frequency(codes, "00")).isEqualTo(1);
        assertThat(Collections.frequency(codes, "02")).isEqualTo(7);
        assertThat(history(order)).containsOnlyOnce("Payment completed");
    }

    @Test
    void cancellingWhileMoneyArrivesNeverLosesThePayment() throws Exception {
        for (int round = 0; round < 10; round++) {
            JsonNode order = placeOrder("VNPAY", 1);
            Map<String, String> success = vnpayResult(order, "00", "" + (1000 + round));

            inParallel(List.of(() -> rspCode(success),
                    () -> "" + cancel(order).andReturn().getResponse().getStatus()));

            assertThat(payment(order)).containsEntry("status", "COMPLETED");
            String orderStatus = jdbc.queryForObject("select status from orders where id = ?", String.class, id(order));
            if (orderStatus.equals("CANCELLED")) {
                assertThat(history(order)).contains("refund needed");
                assertThat(stock()).isEqualTo(5);
            } else {
                assertThat(orderStatus).isEqualTo("PROCESSING_FINISH");
                assertThat(stock()).isEqualTo(4);
                jdbc.update("update inventory set quantity = 5");
            }
        }
    }

    // ---------------------------------------------------------------- cổng thanh toán giả

    private static final String MOMO_ACCEPTED = "{\"resultCode\":0,\"payUrl\":\"https://momo.example.com/pay\"}";

    // Giữ lại nội dung app gửi cho MoMo để kiểm tra
    private List<JsonNode> momoAccepts() {
        List<JsonNode> sent = new ArrayList<>();
        momo.expect(requestTo(MOMO_ENDPOINT)).andExpect(method(HttpMethod.POST)).andRespond(request -> {
            sent.add(json.readTree(((MockClientHttpRequest) request).getBodyAsString()));
            return withSuccess(MOMO_ACCEPTED, MediaType.APPLICATION_JSON).createResponse(request);
        });
        return sent;
    }

    private static Map<String, Object> momoResult(String reference, long amount, int resultCode) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("orderType", "momo_wallet");
        body.put("amount", amount);
        body.put("partnerCode", "PARTNER");
        body.put("orderId", reference);
        body.put("extraData", "");
        body.put("transId", 4088878653L);
        body.put("responseTime", 1721720663942L);
        body.put("resultCode", resultCode);
        body.put("message", "Thành công.");
        body.put("payType", "qr");
        body.put("requestId", reference);
        body.put("orderInfo", "Thanh toan don hang");
        body.put("signature", hmac("HmacSHA256", MOMO_SECRET, "accessKey=ACCESS&amount=" + amount
                + "&extraData=&message=Thành công.&orderId=" + reference
                + "&orderInfo=Thanh toan don hang&orderType=momo_wallet&partnerCode=PARTNER&payType=qr"
                + "&requestId=" + reference + "&responseTime=1721720663942&resultCode=" + resultCode
                + "&transId=4088878653"));
        return body;
    }

    private ResultActions momoWebhook(Map<String, Object> body) throws Exception {
        return mvc.perform(post("/api/payment/webhook/momo")
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private Map<String, String> vnpayResult(JsonNode order, String code, String transactionNo) throws Exception {
        Map<String, String> sent = query(order.at("/paymentResponse/url").asText());
        Map<String, String> result = new TreeMap<>();
        for (String name : List.of("vnp_TmnCode", "vnp_Amount", "vnp_OrderInfo", "vnp_TxnRef")) {
            result.put(name, sent.get(name));
        }
        result.put("vnp_BankCode", "NCB");
        result.put("vnp_CardType", "ATM");
        result.put("vnp_PayDate", "20261228103111");
        result.put("vnp_TransactionNo", transactionNo);
        result.put("vnp_ResponseCode", code);
        result.put("vnp_TransactionStatus", code.equals("00") ? "00" : "02");
        return sign(result);
    }

    private static Map<String, String> sign(Map<String, String> params) throws Exception {
        params.remove("vnp_SecureHash");
        params.put("vnp_SecureHash", vnpaySignature(params));
        return params;
    }

    private static String vnpaySignature(Map<String, String> params) throws Exception {
        StringBuilder data = new StringBuilder();
        for (Map.Entry<String, String> param : new TreeMap<>(params).entrySet()) {
            data.append(data.isEmpty() ? "" : "&").append(param.getKey()).append('=')
                    .append(URLEncoder.encode(param.getValue(), StandardCharsets.US_ASCII));
        }
        return hmac("HmacSHA512", VNPAY_SECRET, data.toString());
    }

    private ResultActions vnpayWebhook(Map<String, String> params) throws Exception {
        return request(get("/api/payment/webhook/vnpay"), params).andExpect(status().isOk());
    }

    private String rspCode(Map<String, String> params) throws Exception {
        return body(vnpayWebhook(params)).get("RspCode").asText();
    }

    private static String hmac(String algorithm, String key, String data) throws Exception {
        Mac mac = Mac.getInstance(algorithm);
        mac.init(new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), algorithm));
        return HexFormat.of().formatHex(mac.doFinal(data.getBytes(StandardCharsets.UTF_8)));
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

    private JsonNode placeOrder(String paymentMethod, int quantity) throws Exception {
        return body(orderNow(aliceToken, paymentMethod, quantity).andExpect(status().isCreated())).get("data");
    }

    private ResultActions orderNow(String token, String paymentMethod, int quantity) throws Exception {
        return send(post("/api/v1/orders/direct"), token, Map.of("productId", dress, "quantity", quantity,
                "recipientName", "Lan", "recipientPhone", "0912345678", "shippingAddress", "Ha Noi", "paymentMethod", paymentMethod));
    }

    private ResultActions initiate(String token, JsonNode order) throws Exception {
        return send(post("/api/payment/initiate"), token, Map.of("orderId", id(order)));
    }

    private ResultActions getOrder(JsonNode order) throws Exception {
        return send(get("/api/v1/orders/" + id(order)), aliceToken, null).andExpect(status().isOk());
    }

    private ResultActions cancel(JsonNode order) throws Exception {
        return send(patch("/api/v1/orders/" + id(order) + "/cancel"), aliceToken, null);
    }

    private ResultActions confirmManually(String token, JsonNode order) throws Exception {
        long paymentId = order.at("/paymentResponse/id").asLong();
        return send(post("/api/payment/" + paymentId + "/confirm-manual"), token, null);
    }

    private ResultActions send(MockHttpServletRequestBuilder request, String token, Object body) throws Exception {
        request.header("Authorization", "Bearer " + token);
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        }
        return mvc.perform(request);
    }

    private ResultActions request(MockHttpServletRequestBuilder request, Map<String, String> params) throws Exception {
        params.forEach(request::param);
        return mvc.perform(request);
    }

    private static List<String> inParallel(List<Callable<String>> requests) throws Exception {
        CyclicBarrier start = new CyclicBarrier(requests.size());
        ExecutorService pool = Executors.newFixedThreadPool(requests.size());
        try {
            List<Future<String>> running = new ArrayList<>();
            for (Callable<String> request : requests) {
                running.add(pool.submit(() -> {
                    start.await();
                    return request.call();
                }));
            }
            List<String> results = new ArrayList<>();
            for (Future<String> result : running) {
                results.add(result.get());
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }

    private static Map<String, String> query(String url) {
        Map<String, String> params = new TreeMap<>();
        UriComponentsBuilder.fromUriString(url).build().getQueryParams().forEach((name, values) ->
                params.put(name, URLDecoder.decode(values.get(0), StandardCharsets.UTF_8)));
        return params;
    }

    private static Timestamp minutesAgo(int minutes) {
        return Timestamp.valueOf(LocalDateTime.now().minusMinutes(minutes));
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private static long id(JsonNode order) {
        return order.get("orderId").asLong();
    }

    private void assertOrder(JsonNode order, String orderStatus, String paymentStatus) {
        assertThat(jdbc.queryForObject("select status from orders where id = ?", String.class, id(order)))
                .isEqualTo(orderStatus);
        assertThat(payment(order)).containsEntry("status", paymentStatus);
    }

    private Map<String, Object> payment(JsonNode order) {
        return jdbc.queryForMap("select status, transaction_id, payment_date, qr_url from payments where order_id = ?",
                id(order));
    }

    private String history(JsonNode order) {
        return String.join("\n", jdbc.queryForList(
                "select notes from order_history where order_id = ? order by id", String.class, id(order)));
    }

    private int stock() {
        return jdbc.queryForObject("select quantity from inventory where product_id = ?", Integer.class, dress);
    }
}
