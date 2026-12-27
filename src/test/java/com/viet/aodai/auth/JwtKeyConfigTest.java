package com.viet.aodai.auth;

import com.viet.aodai.auth.domain.security.JwtKeyConfig;
import org.junit.jupiter.api.Test;

import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtKeyConfigTest {

    private final JwtKeyConfig config = new JwtKeyConfig();

    @Test
    void rejectsKeyTooShortForHs512() {
        String shortKey = Base64.getEncoder().encodeToString(new byte[48]);

        assertThatThrownBy(() -> config.jwtSigningKey(shortKey))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("64");
    }

    @Test
    void usesConfiguredKey() {
        byte[] bytes = new byte[64];
        bytes[0] = 7;

        assertThat(config.jwtSigningKey(Base64.getEncoder().encodeToString(bytes)).getEncoded()).isEqualTo(bytes);
    }

    @Test
    void generatesRandomKeyWhenNotConfigured() {
        assertThat(config.jwtSigningKey("").getEncoded())
                .hasSizeGreaterThanOrEqualTo(64)
                .isNotEqualTo(config.jwtSigningKey("").getEncoded());
    }
}
