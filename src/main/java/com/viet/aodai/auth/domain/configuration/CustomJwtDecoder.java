package com.viet.aodai.auth.domain.configuration;


import com.nimbusds.jose.JOSEException;
import com.viet.aodai.auth.domain.entity.RefreshToken;
import com.viet.aodai.auth.domain.enumeration.TokenType;
import com.viet.aodai.auth.domain.security.JwtProperties;
import com.viet.aodai.auth.domain.security.JwtTokenProvider;
import com.viet.aodai.auth.repository.InvalidateAccessTokenRepository;
import com.viet.aodai.core.common.exception.AuthException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.http.client.UserTokenHandler;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;

import java.text.ParseException;
import java.time.Duration;
import java.util.Objects;

@Component
@RequiredArgsConstructor
public class CustomJwtDecoder implements JwtDecoder {

    private final SecretKey secretKey;

    private final JwtProperties jwtProperties;

    private final InvalidateAccessTokenRepository invalidateAccessTokenRepository;

    // volatile để đảm bảo visibility giữa các thread
    private volatile NimbusJwtDecoder jwtDecoder;

    @Override
    public Jwt decode(String token) throws JwtException {
        // Double-checked locking – hiệu suất cao hơn synchronized method
        NimbusJwtDecoder localDecoder = jwtDecoder;
        if (localDecoder == null) {
            synchronized (this) {
                localDecoder = jwtDecoder;
                if (localDecoder == null) {
                    jwtDecoder = localDecoder = createDecoder();
                }
            }
        }
        // decode instance do hàm createDecoder tạo ra
        Jwt jwt = localDecoder.decode(token);

        // token đã đăng xuất vẫn đúng chữ ký và còn hạn, nên phải tra trong database
        if (jwt.getId() == null || invalidateAccessTokenRepository.isTokenInvalidated(jwt.getId())) {
            throw new BadJwtException("Token has been revoked");
        }
        return jwt;
    }

    private NimbusJwtDecoder createDecoder() {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(secretKey)
                .macAlgorithm(MacAlgorithm.HS512)
                .build();

        // Chain validators
        OAuth2TokenValidator<Jwt> validator = new DelegatingOAuth2TokenValidator<>(
                new JwtTimestampValidator(Duration.ofSeconds(60)),  // clock skew 60s
                new JwtIssuerValidator(jwtProperties.getIssuer()),
                // refresh token không được dùng để gọi API
                new JwtClaimValidator<String>("type", TokenType.ACCESS.name()::equals)
                // Thêm nếu cần: new AudienceValidator("your-api-audience"),
                // new JwtClaimValidator<>("roles", claims -> claims.contains("USER"))
        );

        decoder.setJwtValidator(validator);
        return decoder;
    }
}
