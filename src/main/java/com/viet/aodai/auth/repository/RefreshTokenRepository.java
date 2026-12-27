package com.viet.aodai.auth.repository;

import com.viet.aodai.auth.domain.entity.RefreshToken;
import com.viet.aodai.auth.repository.custom.RefreshTokenRepositoryCustom;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface RefreshTokenRepository extends JpaRepository<RefreshToken, UUID>, RefreshTokenRepositoryCustom {
    Optional<RefreshToken> findByToken(String token);

    @Modifying
    @Query(
            value = """
                    UPDATE refresh_tokens
                    SET revoked = true, revoke_reason = :reason, revoke_at = NOW()
                    WHERE token = :token AND revoked = false
                    """,
            nativeQuery = true
    )
    void revoke(@Param("token") String token, @Param("reason") String reason);

    @Modifying
    @Query(
            value = """
                    UPDATE refresh_tokens
                    SET revoked = true, revoke_reason = :reason, revoke_at = NOW()
                    WHERE user_id = :userId AND revoked = false
                    """,
            nativeQuery = true
    )
    void revokeAllByUserId(@Param("userId") UUID userId, @Param("reason") String reason);

    @Modifying
    @Query(value = "DELETE FROM refresh_tokens WHERE expiry_date < NOW()", nativeQuery = true)
    void deleteExpired();
}
