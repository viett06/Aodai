package com.viet.aodai.order.domain.enumeration;

public enum OrderStatus {
    FAIL,
    PENDING,
    PROCESSING_FINISH,
    SHIPPED,
    DELIVERED,
    CANCELLED;

    // PENDING -> PROCESSING_FINISH -> SHIPPED -> DELIVERED, hủy được cho tới khi giao xong
    public boolean canChangeTo(OrderStatus next) {
        return switch (this) {
            case PENDING -> next == PROCESSING_FINISH || next == CANCELLED;
            case PROCESSING_FINISH -> next == SHIPPED || next == CANCELLED;
            case SHIPPED -> next == DELIVERED || next == CANCELLED; // khách không nhận hàng
            case DELIVERED, CANCELLED, FAIL -> false;
        };
    }
}
