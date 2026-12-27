package com.viet.aodai.payment.service.impl;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Locale;

/** Ký và kiểm tra chữ ký HMAC, dùng chung cho các cổng thanh toán. */
final class HmacSigner {
    private HmacSigner() {
    }

    static String sign(String algorithm, String key, String data) {
        try {
            Mac mac = Mac.getInstance(algorithm);
            mac.init(new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), algorithm));
            return HexFormat.of().formatHex(mac.doFinal(data.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Error calculating " + algorithm, e);
        }
    }

    // MessageDigest.isEqual luôn so hết chuỗi, không để lộ đã đúng bao nhiêu ký tự qua thời gian trả lời
    static boolean matches(String algorithm, String key, String data, String signature) {
        if (key.isBlank() || signature == null) {
            return false;
        }
        return MessageDigest.isEqual(
                sign(algorithm, key, data).getBytes(StandardCharsets.UTF_8),
                signature.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8));
    }
}
