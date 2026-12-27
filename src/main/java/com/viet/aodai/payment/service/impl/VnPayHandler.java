package com.viet.aodai.payment.service.impl;

import com.viet.aodai.core.common.exception.PaymentGatewayException;
import com.viet.aodai.payment.domain.entity.Payment;
import com.viet.aodai.payment.domain.enumeration.PaymentMethod;
import com.viet.aodai.payment.domain.enumeration.PaymentStatus;
import com.viet.aodai.payment.domain.response.CallBackResult;
import com.viet.aodai.payment.service.PaymentGatewayHandler;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

/** VNPay 2.1.0: https://sandbox.vnpayment.vn/apis/docs/thanh-toan-pay/pay.html */
@Component
@RequiredArgsConstructor
public class VnPayHandler implements PaymentGatewayHandler {
    private static final String ALGORITHM = "HmacSHA512";
    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
    private static final ZoneId VIETNAM = ZoneId.of("Asia/Ho_Chi_Minh");

    private final HttpServletRequest httpRequest; // Spring tự trỏ tới request đang xử lý

    @Value("${spring.vnpay.url}")
    private String vnpayUrl;
    @Value("${spring.vnpay.tmnCode}")
    private String tmnCode;
    @Value("${spring.vnpay.hashSecret}")
    private String hashSecret;
    @Value("${spring.vnpay.returnUrl}")
    private String defaultReturnUrl;

    @Override
    public PaymentMethod supportedMethod() {
        return PaymentMethod.VNPAY;
    }

    @Override
    public void requireConfigured() {
        if (tmnCode.isBlank() || hashSecret.isBlank()) {
            throw new PaymentGatewayException("VNPay is not configured");
        }
    }

    @Override
    public String initiate(Payment payment, String reference, String returnUrl, LocalDateTime expiresAt) {
        Map<String, String> params = new TreeMap<>(); // VNPay yêu cầu xếp tham số theo tên
        params.put("vnp_Version", "2.1.0");
        params.put("vnp_Command", "pay");
        params.put("vnp_TmnCode", tmnCode);
        params.put("vnp_Amount", payment.getAmount().movePointRight(2).toBigInteger().toString()); // số tiền x 100
        params.put("vnp_CurrCode", "VND");
        params.put("vnp_TxnRef", reference);
        params.put("vnp_OrderInfo", "Thanh toan don hang " + payment.getOrder().getOrderNumber());
        params.put("vnp_OrderType", "250000");
        params.put("vnp_Locale", "vn");
        params.put("vnp_ReturnUrl", returnUrl != null ? returnUrl : defaultReturnUrl);
        params.put("vnp_IpAddr", httpRequest.getRemoteAddr());
        params.put("vnp_CreateDate", vietnamTime(LocalDateTime.now()));
        params.put("vnp_ExpireDate", vietnamTime(expiresAt));

        String query = toQuery(params);
        return vnpayUrl + "?" + query + "&vnp_SecureHash=" + HmacSigner.sign(ALGORITHM, hashSecret, query);
    }

    @Override
    public CallBackResult processWebhook(Map<String, String> params) {
        Map<String, String> signedParams = new TreeMap<>(params);
        signedParams.keySet().removeIf(name -> !name.startsWith("vnp_")
                || name.equals("vnp_SecureHash") || name.equals("vnp_SecureHashType"));

        if (!HmacSigner.matches(ALGORITHM, hashSecret, toQuery(signedParams), params.get("vnp_SecureHash"))) {
            return CallBackResult.invalid();
        }

        return CallBackResult.builder()
                .isValid(true)
                .newStatus(toStatus(params.get("vnp_ResponseCode"), params.get("vnp_TransactionStatus")))
                .transactionId(params.get("vnp_TransactionNo"))
                .reference(params.get("vnp_TxnRef"))
                .amount(new BigDecimal(params.get("vnp_Amount")).movePointLeft(2))
                .build();
    }

    private static PaymentStatus toStatus(String responseCode, String transactionStatus) {
        if ("00".equals(responseCode) && "00".equals(transactionStatus)) {
            return PaymentStatus.COMPLETED;
        }
        // 07: đã trừ tiền nhưng VNPay nghi ngờ gian lận, đang kiểm tra
        if ("07".equals(responseCode) || "07".equals(transactionStatus)) {
            return PaymentStatus.PENDING;
        }
        return PaymentStatus.FAILED;
    }

    // Chuỗi để ký cũng chính là query string, giá trị phải được URL encode
    private static String toQuery(Map<String, String> params) {
        return params.entrySet().stream()
                .filter(param -> !param.getValue().isEmpty())
                .map(param -> param.getKey() + "=" + URLEncoder.encode(param.getValue(), StandardCharsets.US_ASCII))
                .collect(Collectors.joining("&"));
    }

    // VNPay tính giờ theo GMT+7, còn server có thể chạy ở múi giờ khác
    private static String vietnamTime(LocalDateTime serverTime) {
        return serverTime.atZone(ZoneId.systemDefault()).withZoneSameInstant(VIETNAM).format(DATE_FORMAT);
    }
}
