package com.viet.aodai.payment.service.impl;

import com.viet.aodai.core.common.exception.AuthException;
import com.viet.aodai.core.common.exception.InvalidOrderStateException;
import com.viet.aodai.order.domain.entity.Order;
import com.viet.aodai.order.domain.enumeration.CancelledByType;
import com.viet.aodai.order.domain.enumeration.OrderStatus;
import com.viet.aodai.order.repository.OrderRepository;
import com.viet.aodai.order.service.OrderProcessor;
import com.viet.aodai.payment.domain.entity.Payment;
import com.viet.aodai.payment.domain.enumeration.PaymentMethod;
import com.viet.aodai.payment.domain.enumeration.PaymentStatus;
import com.viet.aodai.payment.domain.enumeration.WebhookResult;
import com.viet.aodai.payment.domain.request.PaymentInitiateRequest;
import com.viet.aodai.payment.domain.response.CallBackResult;
import com.viet.aodai.payment.domain.response.PaymentInitiateResponse;
import com.viet.aodai.payment.repository.PaymentRepository;
import com.viet.aodai.payment.service.PaymentGatewayHandler;
import com.viet.aodai.payment.service.PaymentService;
import com.viet.aodai.user.domain.enumeration.UserRole;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Slf4j
@Service
public class PaymentServiceImpl implements PaymentService {
    // Mã gửi cho cổng: "<id payment>T<8 ký tự ngẫu nhiên>", ví dụ 12T9f3ac01b
    private static final Pattern REFERENCE = Pattern.compile("(\\d{1,18})T[0-9a-f]{8}");

    private final PaymentRepository paymentRepository;
    private final OrderRepository orderRepository;
    private final OrderProcessor orderProcessor;
    private final Map<PaymentMethod, PaymentGatewayHandler> handlers;
    private final int expireMinutes;
    private final String frontendUrl;

    public PaymentServiceImpl(PaymentRepository paymentRepository,
                              OrderProcessor orderProcessor,
                              OrderRepository orderRepository,
                              List<PaymentGatewayHandler> handlerList,
                              @Value("${payment.expire-minutes}") int expireMinutes,
                              @Value("${payment.frontend-url}") String frontendUrl) {
        this.paymentRepository = paymentRepository;
        this.orderProcessor = orderProcessor;
        this.orderRepository = orderRepository;
        this.handlers = handlerList.stream()
                .collect(Collectors.toMap(PaymentGatewayHandler::supportedMethod, h -> h));
        this.expireMinutes = expireMinutes;
        this.frontendUrl = frontendUrl;
    }

    @Override
    public void requireAvailable(PaymentMethod method) {
        getHandler(method).requireConfigured();
    }

    @Override
    public PaymentInitiateResponse initiatePayment(UUID userId, PaymentInitiateRequest request) {
        // Đơn của người khác cũng báo "not found" để không lộ sự tồn tại của đơn đó
        Payment payment = paymentRepository.findByOrderIdAndUserId(request.getOrderId(), userId)
                .orElseThrow(() -> new AuthException("Order not found"));
        return initiatePayment(payment, request.getReturnUrl());
    }

    // Không dùng @Transactional: MoMo có thể trả lời chậm, không được giữ khóa database trong lúc chờ
    @Override
    public PaymentInitiateResponse initiatePayment(Payment payment, String returnUrl) {
        PaymentMethod method = payment.getPaymentMethod();
        PaymentGatewayHandler handler = getHandler(method);
        handler.requireConfigured();

        if (payment.getStatus() != PaymentStatus.PENDING) {
            throw new InvalidOrderStateException("Payment already processed: " + payment.getStatus());
        }
        LocalDateTime expiresAt = payment.getCreatedAt().plusMinutes(expireMinutes);
        if (method.isOnline() && LocalDateTime.now().isAfter(expiresAt)) {
            throw new InvalidOrderStateException("Payment time is over, please place a new order");
        }

        String reference = payment.getId() + "T" + UUID.randomUUID().toString().substring(0, 8);
        String url = handler.initiate(payment, reference, StringUtils.hasText(returnUrl) ? returnUrl : null, expiresAt);

        if (url != null) {
            String qrUrl = method == PaymentMethod.BANK_TRANSFER ? url : null;
            // Đơn có thể vừa bị hủy hoặc vừa được trả tiền trong lúc chờ cổng thanh toán
            if (paymentRepository.saveAttempt(payment.getId(), reference, qrUrl) == 0) {
                throw new InvalidOrderStateException("Payment already processed");
            }
        }

        log.info("Payment initiated: {}, reference: {}", method, reference);
        return buildPaymentResponse(method, url, payment.getId());
    }

    @Override
    @Transactional
    public WebhookResult handleWebhook(PaymentMethod method, Map<String, String> params) {
        CallBackResult result = getHandler(method).processWebhook(params);
        if (!result.isValid()) {
            log.warn("{} webhook has an invalid signature", method);
            return WebhookResult.INVALID_SIGNATURE;
        }

        Payment payment = findPaymentId(result.getReference())
                .flatMap(this::lockPayment)
                .filter(found -> found.getPaymentMethod() == method)
                .orElse(null);
        if (payment == null) {
            log.warn("{} webhook for unknown payment {}", method, result.getReference());
            return WebhookResult.PAYMENT_NOT_FOUND;
        }
        if (payment.getAmount().compareTo(result.getAmount()) != 0) {
            log.error("{} webhook for payment {}: expected {} but got {}",
                    method, payment.getId(), payment.getAmount(), result.getAmount());
            return WebhookResult.INVALID_AMOUNT;
        }

        return switch (result.getNewStatus()) {
            case COMPLETED -> handleSuccess(payment, result);
            case FAILED -> handleFailure(payment, result);
            default -> handleReview(payment, result);
        };
    }

    private WebhookResult handleSuccess(Payment payment, CallBackResult result) {
        // Cổng gửi lại cùng một giao dịch
        if (payment.getStatus() == PaymentStatus.COMPLETED
                && Objects.equals(result.getTransactionId(), payment.getTransactionId())) {
            return WebhookResult.ALREADY_PROCESSED;
        }
        orderProcessor.processPaymentResult(payment, PaymentStatus.COMPLETED, result.getTransactionId());
        return WebhookResult.CONFIRMED;
    }

    private WebhookResult handleFailure(Payment payment, CallBackResult result) {
        if (payment.getStatus() != PaymentStatus.PENDING) {
            return WebhookResult.ALREADY_PROCESSED;
        }
        // Khách đã tạo link mới thì link cũ hỏng hay hết hạn không được làm hủy đơn
        if (result.getReference().equals(payment.getGatewayRef())) {
            orderProcessor.processPaymentResult(payment, PaymentStatus.FAILED, result.getTransactionId());
        }
        return WebhookResult.CONFIRMED;
    }

    // Lưu mã giao dịch để đơn không bị tự hủy khi hết giờ, admin kiểm tra rồi xử lý
    private WebhookResult handleReview(Payment payment, CallBackResult result) {
        if (payment.getStatus() != PaymentStatus.PENDING) {
            return WebhookResult.ALREADY_PROCESSED;
        }
        log.warn("Payment {} is being reviewed by {}, transaction {}",
                payment.getId(), payment.getPaymentMethod(), result.getTransactionId());
        payment.setTransactionId(result.getTransactionId());
        return WebhookResult.CONFIRMED;
    }

    @Override
    @Transactional(readOnly = true)
    public URI getReturnPage(PaymentMethod method, Map<String, String> params) {
        CallBackResult result = getHandler(method).processWebhook(params);
        UriComponentsBuilder page = UriComponentsBuilder.fromUriString(frontendUrl).pathSegment("orders");

        Long orderId = !result.isValid() ? null : findPaymentId(result.getReference())
                .flatMap(paymentRepository::findOrderIdByPaymentId)
                .orElse(null);
        if (orderId == null) {
            return page.queryParam("payment_status", "invalid").build().toUri();
        }
        return page.pathSegment(orderId.toString())
                .queryParam("payment_status", result.getNewStatus().name().toLowerCase())
                .build().toUri();
    }

    @Override
    @Transactional
    public void confirmPaymentManually(Long paymentId) {
        Payment payment = lockPayment(paymentId)
                .orElseThrow(() -> new AuthException("Payment not found"));

        if (payment.getPaymentMethod().isOnline()) {
            throw new InvalidOrderStateException(
                    "Manual confirmation not allowed for: " + payment.getPaymentMethod());
        }
        if (payment.getStatus() != PaymentStatus.PENDING) {
            throw new InvalidOrderStateException("Payment already processed: " + payment.getStatus());
        }

        orderProcessor.processPaymentResult(payment, PaymentStatus.COMPLETED, null);
        log.info("Payment {} manually confirmed by admin", paymentId);
    }

    @Override
    @Transactional
    public void expirePayment(Long paymentId) {
        lockPayment(paymentId)
                // Kết quả thanh toán có thể vừa về trước khi khóa được đơn
                .filter(payment -> payment.getStatus() == PaymentStatus.PENDING
                        && payment.getTransactionId() == null
                        && payment.getOrder().getStatus() == OrderStatus.PENDING)
                .ifPresent(payment -> orderProcessor.cancelOrder(payment.getOrder(), payment, PaymentStatus.CANCELED,
                        CancelledByType.SYSTEM, UserRole.SYSTEM.name(), "Payment was not completed in time"));
    }

    // Khóa đơn trước rồi mới đọc payment, để webhook, hủy đơn và job hết hạn không ghi đè nhau
    private Optional<Payment> lockPayment(Long paymentId) {
        return paymentRepository.findOrderIdByPaymentId(paymentId)
                .flatMap(orderRepository::findByIdForUpdate)
                .map(Order::getPayment);
    }

    private static Optional<Long> findPaymentId(String reference) {
        Matcher matcher = REFERENCE.matcher(reference == null ? "" : reference);
        return matcher.matches() ? Optional.of(Long.valueOf(matcher.group(1))) : Optional.empty();
    }

    private PaymentGatewayHandler getHandler(PaymentMethod method) {
        PaymentGatewayHandler handler = handlers.get(method);
        if (handler == null) {
            throw new AuthException("Payment method not supported: " + method);
        }
        return handler;
    }

    private PaymentInitiateResponse buildPaymentResponse(PaymentMethod method, String url, Long paymentId) {
        PaymentInitiateResponse.PaymentInitiateResponseBuilder builder =
                PaymentInitiateResponse.builder()
                        .paymentId(paymentId);
        switch (method){
            case COD:
                return builder
                        .action("COD")
                        .message("Order created - Cash on Delivery")
                        .build();
            case BANK_TRANSFER:
                return builder
                        .action("BANK_TRANSFER")
                        .url(url)
                        .message("Scan QR code to transfer")
                        .build();

            case MOMO:
                return builder
                        .action("MOMO")
                        .url(url)
                        .message("Redirecting to MoMo payment")
                        .build();

            case VNPAY:
                return builder
                        .action("VN_PAY")
                        .url(url)
                        .message("Redirecting to VNPay payment")
                        .build();

            default:
                throw new UnsupportedOperationException(
                        "Unsupported payment method: " + method);

        }
    }
}
