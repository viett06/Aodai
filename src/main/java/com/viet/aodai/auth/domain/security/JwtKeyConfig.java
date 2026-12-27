package com.viet.aodai.auth.domain.security;

import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;

import javax.crypto.SecretKey;

@Slf4j
@Configuration
public class JwtKeyConfig {

    private static final int MIN_KEY_BYTES = 64; // HS512 yêu cầu tối thiểu 512 bits

    // Nơi ký và nơi kiểm tra token dùng chung bean này nên không thể lệch key
    @Bean
    public SecretKey jwtSigningKey(@Value("${spring.jwt.signerKey:}") String signerKey) {
        if (!StringUtils.hasText(signerKey)) {
            log.warn("SECRET_KEY is not set: using a random JWT key, all tokens become invalid after a restart");
            return Keys.secretKeyFor(SignatureAlgorithm.HS512);
        }

        byte[] keyBytes = Decoders.BASE64.decode(signerKey.trim());
        if (keyBytes.length < MIN_KEY_BYTES) {
            throw new IllegalStateException("SECRET_KEY must be Base64 of at least " + MIN_KEY_BYTES
                    + " bytes for HS512, but it has " + keyBytes.length);
        }
        return Keys.hmacShaKeyFor(keyBytes);
    }
}
