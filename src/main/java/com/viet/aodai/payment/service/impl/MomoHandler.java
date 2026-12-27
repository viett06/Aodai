package com.viet.aodai.payment.service.impl;

import com.viet.aodai.core.common.exception.PaymentGatewayException;
import com.viet.aodai.payment.domain.entity.Payment;
import com.viet.aodai.payment.domain.enumeration.PaymentMethod;
import com.viet.aodai.payment.domain.enumeration.PaymentStatus;
import com.viet.aodai.payment.domain.response.CallBackResult;
import com.viet.aodai.payment.service.PaymentGatewayHandler;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

/** Ví MoMo (captureWallet): https://developers.momo.vn/v3/docs/payment/api/wallet/onetime/ */
@Slf4j
@Component
@RequiredArgsConstructor
public class MomoHandler implements PaymentGatewayHandler {
    private static final String ALGORITHM = "HmacSHA256";
    // Các trường MoMo ký trong kết quả trả về, ngoài accessKey
    private static final List<String> SIGNED_FIELDS = List.of("amount", "extraData", "message", "orderId",
            "orderInfo", "orderType", "partnerCode", "payType", "requestId", "responseTime", "resultCode", "transId");

    private final RestTemplate restTemplate;

    @Value("${spring.momo.endpoint}")
    private String endpoint;
    @Value("${spring.momo.partnerCode}")
    private String partnerCode;
    @Value("${spring.momo.accessKey}")
    private String accessKey;
    @Value("${spring.momo.secretKey}")
    private String secretKey;
    @Value("${spring.momo.returnUrl}")
    private String defaultReturnUrl;
    @Value("${spring.momo.ipnUrl}")
    private String ipnUrl;

    @Override
    public PaymentMethod supportedMethod() {
        return PaymentMethod.MOMO;
    }

    @Override
    public void requireConfigured() {
        if (partnerCode.isBlank() || accessKey.isBlank() || secretKey.isBlank()) {
            throw new PaymentGatewayException("MoMo is not configured");
        }
    }

    // MoMo captureWallet không có tham số hạn thanh toán nên không dùng expiresAt
    @Override
    public String initiate(Payment payment, String reference, String returnUrl, LocalDateTime expiresAt) {
        Map<String, Object> payload = new TreeMap<>(); // chữ ký ghép các trường theo tên từ a đến z
        payload.put("partnerCode", partnerCode);
        payload.put("requestType", "captureWallet");
        payload.put("ipnUrl", ipnUrl);
        payload.put("redirectUrl", returnUrl != null ? returnUrl : defaultReturnUrl);
        payload.put("orderId", reference);
        payload.put("requestId", reference);
        payload.put("amount", payment.getAmount().longValue());
        payload.put("orderInfo", "Thanh toan don hang " + payment.getOrder().getOrderNumber());
        payload.put("extraData", "");
        payload.put("signature", HmacSigner.sign(ALGORITHM, secretKey, toRawSignature(payload)));
        payload.put("lang", "vi"); // không nằm trong chữ ký

        Map<?, ?> response;
        try {
            response = restTemplate.postForObject(endpoint, payload, Map.class);
        } catch (RestClientException e) {
            throw new PaymentGatewayException("Cannot connect to MoMo", e);
        }
        if (response == null || !Integer.valueOf(0).equals(response.get("resultCode"))
                || !(response.get("payUrl") instanceof String payUrl)) {
            log.error("MoMo rejected payment {}: {}", reference, response);
            throw new PaymentGatewayException("MoMo rejected the payment request");
        }
        return payUrl;
    }

    @Override
    public CallBackResult processWebhook(Map<String, String> params) {
        Map<String, Object> signedParams = new TreeMap<>();
        SIGNED_FIELDS.forEach(field -> signedParams.put(field, params.getOrDefault(field, "")));

        if (!HmacSigner.matches(ALGORITHM, secretKey, toRawSignature(signedParams), params.get("signature"))) {
            return CallBackResult.invalid();
        }

        return CallBackResult.builder()
                .isValid(true)
                .newStatus(switch (params.get("resultCode")) {
                    case "0" -> PaymentStatus.COMPLETED;
                    case "9000" -> PaymentStatus.PENDING; // MoMo mới giữ tiền, chưa thu
                    default -> PaymentStatus.FAILED;
                })
                .transactionId(params.get("transId"))
                .reference(params.get("orderId"))
                .amount(new BigDecimal(params.get("amount")))
                .build();
    }

    // accessKey luôn đứng đầu, đúng thứ tự a đến z
    private String toRawSignature(Map<String, Object> sortedFields) {
        return "accessKey=" + accessKey + sortedFields.entrySet().stream()
                .map(field -> "&" + field.getKey() + "=" + field.getValue())
                .collect(Collectors.joining());
    }
}
