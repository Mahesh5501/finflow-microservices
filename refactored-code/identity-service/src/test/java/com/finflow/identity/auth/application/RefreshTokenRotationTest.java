package com.finflow.identity.auth.application;

import com.finflow.identity.auth.domain.RefreshToken;
import com.finflow.identity.auth.dto.AuthenticationResponse;
import com.finflow.identity.auth.dto.RegisterResponse;
import com.finflow.identity.auth.persistence.RefreshTokenRepository;
import com.finflow.identity.exception.ApiException;
import com.finflow.identity.organization.audit.persistence.AuditLogRepository;
import com.finflow.identity.security.TokenCrypto;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Opaque refresh tokens: rotation per use, family tracking, reuse detection and logout. */
@SpringBootTest
@Transactional
class RefreshTokenRotationTest {

    @Autowired
    private AuthService authService;
    @Autowired
    private RefreshTokenRepository refreshTokenRepository;
    @Autowired
    private AuditLogRepository auditLogRepository;

    private AuthenticationResponse loginNewUser(String email) {
        RegisterResponse registered = authService.register(email, "password12", "Rotation Tester");
        authService.verifyEmail(registered.token());
        return authService.login(email, "password12");
    }

    private RefreshToken stored(String rawToken) {
        return refreshTokenRepository.findByTokenHash(TokenCrypto.sha256(rawToken)).orElseThrow();
    }

    @Test
    void refreshRotatesTokenWithinTheSameFamilyAndStoresOnlyHashes() {
        AuthenticationResponse login = loginNewUser("rotate@finflow.test");

        AuthenticationResponse refreshed = authService.refresh(login.refreshToken());

        assertNotEquals(login.refreshToken(), refreshed.refreshToken());
        RefreshToken first = stored(login.refreshToken());
        RefreshToken second = stored(refreshed.refreshToken());
        assertEquals(first.getFamilyId(), second.getFamilyId());
        assertTrue(first.isUsed());
        assertTrue(second.isUsable());
        assertNotEquals(login.refreshToken(), first.getTokenHash());
        assertEquals(64, first.getTokenHash().length());
    }

    @Test
    void replayingARotatedTokenRevokesTheWholeFamily() {
        AuthenticationResponse login = loginNewUser("reuse@finflow.test");
        AuthenticationResponse refreshed = authService.refresh(login.refreshToken());

        ApiException reuse = assertThrows(ApiException.class, () -> authService.refresh(login.refreshToken()));
        assertEquals(HttpStatus.UNAUTHORIZED, reuse.getStatus());
        assertEquals("REFRESH_TOKEN_REUSED", reuse.getCode());

        // The legitimate successor is now dead too: the attacker and victim must both log in again.
        ApiException successor = assertThrows(ApiException.class, () -> authService.refresh(refreshed.refreshToken()));
        assertEquals("INVALID_TOKEN", successor.getCode());

        String familyId = stored(login.refreshToken()).getFamilyId();
        List<RefreshToken> family = refreshTokenRepository.findByFamilyId(familyId);
        assertEquals(2, family.size());
        assertTrue(family.stream().allMatch(RefreshToken::isRevoked));
        assertFalse(auditLogRepository.findByActionOrderByIdAsc("REFRESH_TOKEN_REUSE_DETECTED").isEmpty());
    }

    @Test
    void reuseInOneFamilyDoesNotAffectAnotherSession() {
        AuthenticationResponse phone = loginNewUser("two-devices@finflow.test");
        AuthenticationResponse laptop = authService.login("two-devices@finflow.test", "password12");
        assertNotEquals(stored(phone.refreshToken()).getFamilyId(), stored(laptop.refreshToken()).getFamilyId());

        authService.refresh(phone.refreshToken());
        assertThrows(ApiException.class, () -> authService.refresh(phone.refreshToken()));

        AuthenticationResponse laptopRefreshed = authService.refresh(laptop.refreshToken());
        assertNotEquals(laptop.refreshToken(), laptopRefreshed.refreshToken());
    }

    @Test
    void logoutRevokesTheFamilyIncludingRotatedSuccessors() {
        AuthenticationResponse login = loginNewUser("logout-family@finflow.test");
        AuthenticationResponse refreshed = authService.refresh(login.refreshToken());

        authService.logout(refreshed.refreshToken());

        ApiException ex = assertThrows(ApiException.class, () -> authService.refresh(refreshed.refreshToken()));
        assertEquals("INVALID_TOKEN", ex.getCode());
        assertTrue(refreshTokenRepository.findByFamilyId(stored(login.refreshToken()).getFamilyId()).stream()
                .allMatch(RefreshToken::isRevoked));
    }

    @Test
    void unknownTokenIsRejectedWithoutSideEffects() {
        ApiException ex = assertThrows(ApiException.class, () -> authService.refresh("not-a-real-refresh-token"));
        assertEquals("INVALID_TOKEN", ex.getCode());
        authService.logout("not-a-real-refresh-token");
    }
}
