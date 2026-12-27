package com.viet.aodai.payment.domain.enumeration;

public enum WebhookResult {
    CONFIRMED,
    ALREADY_PROCESSED,
    PAYMENT_NOT_FOUND,
    INVALID_AMOUNT,
    INVALID_SIGNATURE
}
