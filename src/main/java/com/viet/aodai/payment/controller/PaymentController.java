package com.viet.aodai.payment.controller;

import com.viet.aodai.payment.domain.enumeration.PaymentMethod;
import com.viet.aodai.payment.domain.enumeration.WebhookResult;
import com.viet.aodai.payment.domain.request.PaymentInitiateRequest;
import com.viet.aodai.payment.domain.response.PaymentInitiateResponse;
import com.viet.aodai.payment.service.PaymentService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

@Slf4j
@RestController
@RequestMapping("/api/payment")
@RequiredArgsConstructor
public class PaymentController {
    private final PaymentService paymentService;

    @PostMapping("/initiate")
    public ResponseEntity<PaymentInitiateResponse> initiate(@AuthenticationPrincipal Jwt jwt,
                                                            @RequestBody @Valid PaymentInitiateRequest request){
        UUID userId = UUID.fromString(jwt.getSubject());
        return ResponseEntity.ok(paymentService.initiatePayment(userId, request));
    }

    // Khách được cổng chuyển về đây sau khi thanh toán. Chỉ để mở đúng trang của frontend,
    // trạng thái đơn do webhook cập nhật vì khách có thể đóng trình duyệt trước khi về tới đây
    @GetMapping("/return/vnpay")
    public ResponseEntity<Void> vnpayReturn(@RequestParam Map<String, String> params) {
        return redirectToFrontend(PaymentMethod.VNPAY, params);
    }

    @GetMapping("/return/momo")
    public ResponseEntity<Void> momoReturn(@RequestParam Map<String, String> params) {
        return redirectToFrontend(PaymentMethod.MOMO, params);
    }

    // VNPay gọi bằng GET và đọc RspCode: 00 và 02 là xong, mã khác thì gửi lại sau 5 phút
    @GetMapping("/webhook/vnpay")
    public Map<String, String> vnpayWebhook(@RequestParam Map<String, String> params) {
        try {
            return switch (paymentService.handleWebhook(PaymentMethod.VNPAY, params)) {
                case CONFIRMED -> vnpayResponse("00", "Confirm Success");
                case PAYMENT_NOT_FOUND -> vnpayResponse("01", "Order not found");
                case ALREADY_PROCESSED -> vnpayResponse("02", "Order already confirmed");
                case INVALID_AMOUNT -> vnpayResponse("04", "Invalid amount");
                case INVALID_SIGNATURE -> vnpayResponse("97", "Invalid signature");
            };
        } catch (RuntimeException e) {
            log.error("Cannot process VNPay webhook", e);
            return vnpayResponse("99", "Unknown error");
        }
    }

    // MoMo gửi JSON và cần nhận lại mã 204
    @PostMapping("/webhook/momo")
    public ResponseEntity<Void> momoWebhook(@RequestBody Map<String, Object> body) {
        Map<String, String> params = new HashMap<>();
        body.forEach((name, value) -> params.put(name, value == null ? "" : value.toString()));

        WebhookResult result = paymentService.handleWebhook(PaymentMethod.MOMO, params);
        return switch (result) {
            case CONFIRMED, ALREADY_PROCESSED -> ResponseEntity.noContent().build();
            default -> ResponseEntity.badRequest().build();
        };
    }

    // Cho admin confirm thủ công
    @PostMapping("/{paymentId}/confirm-manual")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<String> confirmManual(@PathVariable Long paymentId) {
        paymentService.confirmPaymentManually(paymentId);
        return ResponseEntity.ok("Payment confirmed manually");
    }

    private ResponseEntity<Void> redirectToFrontend(PaymentMethod method, Map<String, String> params) {
        return ResponseEntity.status(HttpStatus.FOUND)
                .location(paymentService.getReturnPage(method, params))
                .build();
    }

    private static Map<String, String> vnpayResponse(String code, String message) {
        return Map.of("RspCode", code, "Message", message);
    }
}
