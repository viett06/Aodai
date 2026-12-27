package com.viet.aodai.payment.service.impl;

import com.viet.aodai.core.common.exception.PaymentGatewayException;
import com.viet.aodai.payment.domain.entity.Payment;
import com.viet.aodai.payment.domain.enumeration.PaymentMethod;
import com.viet.aodai.payment.service.PaymentGatewayHandler;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;

import java.time.LocalDateTime;

/**
 * Chuyển khoản bằng mã VietQR. Link ảnh QR tự ghép được, không phải gọi API.
 * Ngân hàng không báo về nên admin xem sao kê rồi xác nhận bằng confirm-manual.
 */
@Component
public class BankTransferHandler implements PaymentGatewayHandler {

    @Value("${spring.vietqr.imageUrl}")
    private String imageUrl;
    @Value("${spring.vietqr.bankId}")
    private String bankId;
    @Value("${spring.vietqr.accountNo}")
    private String accountNo;
    @Value("${spring.vietqr.accountName}")
    private String accountName;

    @Override
    public PaymentMethod supportedMethod() {
        return PaymentMethod.BANK_TRANSFER;
    }

    @Override
    public void requireConfigured() {
        if (bankId.isBlank() || accountNo.isBlank()) {
            throw new PaymentGatewayException("Bank transfer is not configured");
        }
    }

    @Override
    public String initiate(Payment payment, String reference, String returnUrl, LocalDateTime expiresAt) {
        // Nội dung chuyển khoản là mã đơn hàng, để admin tìm được đơn từ sao kê
        return UriComponentsBuilder.fromUriString(imageUrl)
                .pathSegment("{bankId}-{accountNo}-compact2.svg")
                .queryParam("amount", "{amount}")
                .queryParam("addInfo", "{addInfo}")
                .queryParam("accountName", "{accountName}")
                .encode()
                .buildAndExpand(bankId, accountNo, payment.getAmount().toBigInteger(),
                        payment.getNoteContent(), accountName)
                .toUriString();
    }
}
