package com.viet.aodai.payment.domain.enumeration;

public enum PaymentMethod {
    COD,
    BANK_TRANSFER,
    CREDIT_CARD,
    PAYPAL,
    MOMO,
    VNPAY;

    // Trả qua cổng thanh toán, cổng tự báo kết quả. COD và chuyển khoản thì admin xác nhận
    public boolean isOnline() {
        return this != COD && this != BANK_TRANSFER;
    }
}
