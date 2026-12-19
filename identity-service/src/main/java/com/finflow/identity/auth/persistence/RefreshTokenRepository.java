package com.finflow.identity.auth.persistence;

import com.finflow.identity.auth.domain.RefreshToken;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Persistence operations for refresh-token sessions.
 *
 * Only SHA-256 token hashes are stored in the database.
 * Raw refresh tokens are returned to clients but never persisted.
 */
public interface RefreshTokenRepository extends JpaRepository<RefreshToken, Long> {

    Optional<RefreshToken> findByTokenHash(String tokenHash);

    List<RefreshToken> findByFamilyId(String familyId);

    /**
     * Atomically rotates (consumes) a refresh token.
     *
     * The conditional UPDATE is the authoritative check:
     * - only an unused, unrevoked, unexpired token matches;
     * - concurrent requests cannot both consume the same token.
     *
     * @return 1 = consumed; 0 = already used, revoked, expired or unknown.
     * The caller issues a successor only when exactly one row was updated.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update RefreshToken t
               set t.usedAt = :now
             where t.tokenHash = :tokenHash
               and t.usedAt is null
               and t.revoked = false
               and t.expiresAt > :now
            """)
    int consumeIfUsable(@Param("tokenHash") String tokenHash, @Param("now") Instant now);

    /** Revokes every token of one login session (reuse detection / logout). */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update RefreshToken t
               set t.revoked = true
             where t.familyId = :familyId
               and t.revoked = false
            """)
    int revokeFamily(@Param("familyId") String familyId);

    /**
     * Revokes every active refresh session belonging to a user.
     * Used after password changes/resets, role revocation and customer blocking/closure.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update RefreshToken t
               set t.revoked = true
             where t.userId = :userId
               and t.revoked = false
            """)
    int revokeAllForUser(@Param("userId") Long userId);

    /**
     * Removes expired refresh-token records. Used/revoked tokens are kept until expiry so that a
     * replayed (stolen) token is still recognised as reuse rather than "unknown".
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            delete from RefreshToken t
             where t.expiresAt < :cutoff
            """)
    int deleteExpired(@Param("cutoff") Instant cutoff);
}
