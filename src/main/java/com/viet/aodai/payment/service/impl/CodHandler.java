package com.viet.aodai.payment.service.impl;

import com.viet.aodai.payment.domain.entity.Payment;
import com.viet.aodai.payment.domain.enumeration.PaymentMethod;
import com.viet.aodai.payment.service.PaymentGatewayHandler;

import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

@Component
public class CodHandler implements PaymentGatewayHandler {
    @Override
    public PaymentMethod supportedMethod() {
        return PaymentMethod.COD;
    }

    @Override
    public String initiate(Payment payment, String reference, String returnUrl, LocalDateTime expiresAt) {
        return null; // không cần url
    }
}
