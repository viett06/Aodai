package com.viet.aodai.auth.repository;

import com.viet.aodai.auth.domain.entity.InvalidateAccessToken;
import com.viet.aodai.auth.repository.custom.InvalidateAccessTokenRepositoryCustom;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;

@Repository
public interface InvalidateAccessTokenRepository extends JpaRepository<InvalidateAccessToken, String>, InvalidateAccessTokenRepositoryCustom {
    // ON CONFLICT: bấm đăng xuất nhiều lần không bị lỗi
    @Modifying
    @Query(
            value = """
                    INSERT INTO invalidate_tokens(token, expired_at)
                    VALUES (:token, :expiredAt)
                    ON CONFLICT DO NOTHING
                    """,
            nativeQuery = true
    )
    void saveInvalidToken(@Param("token") String token, @Param("expiredAt") LocalDateTime expiredAt);

    @Query(
            value = """
                    SELECT EXISTS (
                    SELECT 1
                    FROM invalidate_tokens
                    WHERE token = :token
                    )
                    """,
            nativeQuery = true
    )
    boolean isTokenInvalidated(@Param("token") String token);

    @Modifying
    @Query(value = "DELETE FROM invalidate_tokens WHERE expired_at < NOW()", nativeQuery = true)
    void deleteExpired();
}
