package com.finflow.identity.auth.application;

import com.finflow.identity.auth.domain.EmailVerificationToken;
import com.finflow.identity.auth.domain.PasswordResetToken;
import com.finflow.identity.auth.domain.RefreshToken;
import com.finflow.identity.auth.domain.User;
import com.finflow.identity.auth.dto.AuthenticationResponse;
import com.finflow.identity.auth.dto.DevTokenResponse;
import com.finflow.identity.auth.dto.RegisterResponse;
import com.finflow.identity.auth.dto.UserProfileResponse;
import com.finflow.identity.auth.persistence.EmailVerificationTokenRepository;
import com.finflow.identity.auth.persistence.PasswordResetTokenRepository;
import com.finflow.identity.auth.persistence.RefreshTokenRepository;
import com.finflow.identity.auth.persistence.UserRepository;
import com.finflow.identity.customer.application.CustomerService;
import com.finflow.identity.customer.domain.CustomerStatus;
import com.finflow.identity.exception.ApiException;
import com.finflow.identity.integration.mail.MailService;
import com.finflow.identity.organization.audit.application.AuditService;
import com.finflow.identity.organization.domain.Membership;
import com.finflow.identity.organization.domain.MembershipStatus;
import com.finflow.identity.organization.domain.OrgRole;
import com.finflow.identity.organization.persistence.MembershipRepository;
import com.finflow.identity.rbac.application.RoleService;
import com.finflow.identity.rbac.domain.PlatformRole;
import com.finflow.identity.security.AccessTokenClaims;
import com.finflow.identity.security.JwtService;
import com.finflow.identity.security.PermissionResolver;
import com.finflow.identity.security.TokenCrypto;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Coordinates account and session workflows.
 *
 * Repositories handle persistence, JwtService handles JWT operations,
 * MailService handles email delivery, and AuditService records security events.
 *
 * <p>Login and refresh use {@code noRollbackFor = ApiException.class}: failure audits and
 * reuse-detection family revocation must commit even though the request is rejected.
 */
@Slf4j
@Service
public class AuthService {

    private final UserRepository userRepository;
    private final MembershipRepository membershipRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PasswordResetTokenRepository passwordResetTokenRepository;
    private final EmailVerificationTokenRepository emailVerificationTokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final MailService mailService;
    private final AuditService auditService;
    private final PermissionResolver permissionResolver;
    private final RoleService roleService;
    private final CustomerService customerService;
    private final long refreshExpirationMs;
    private final long passwordResetExpirationMs;
    private final long emailVerificationExpirationMs;

    public AuthService(
            UserRepository userRepository,
            MembershipRepository membershipRepository,
            RefreshTokenRepository refreshTokenRepository,
            PasswordResetTokenRepository passwordResetTokenRepository,
            EmailVerificationTokenRepository emailVerificationTokenRepository,
            PasswordEncoder passwordEncoder,
            JwtService jwtService,
            MailService mailService,
            AuditService auditService,
            PermissionResolver permissionResolver,
            RoleService roleService,
            CustomerService customerService,
            @Value("${jwt.refresh-expiration-ms}") long refreshExpirationMs,
            @Value("${password-reset-expiration-ms}") long passwordResetExpirationMs,
            @Value("${email-verification-expiration-ms}") long emailVerificationExpirationMs
    ) {
        this.userRepository = userRepository;
        this.membershipRepository = membershipRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.passwordResetTokenRepository = passwordResetTokenRepository;
        this.emailVerificationTokenRepository = emailVerificationTokenRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.mailService = mailService;
        this.auditService = auditService;
        this.permissionResolver = permissionResolver;
        this.roleService = roleService;
        this.customerService = customerService;
        this.refreshExpirationMs = refreshExpirationMs;
        this.passwordResetExpirationMs = passwordResetExpirationMs;
        this.emailVerificationExpirationMs = emailVerificationExpirationMs;
    }

    @Transactional
    public RegisterResponse register(String email, String password) {
        return register(email, password, null);
    }

    /**
     * Self-registration: user + CUSTOMER role + customer profile (PENDING_KYC) + verification token +
     * {@code identity.customer.registered} outbox event, all in one transaction.
     */
    @Transactional
    public RegisterResponse register(String email, String password, String fullName) {
        String normalized = normalizeEmail(email);
        if (userRepository.existsByEmail(normalized)) {
            throw ApiException.conflict("EMAIL_ALREADY_EXISTS", "Email already registered");
        }
        try {
            User user = userRepository.save(new User(normalized, passwordEncoder.encode(password)));
            roleService.ensureRole(user.getId(), PlatformRole.CUSTOMER);
            customerService.createForRegistration(user, fullName);
            String rawVerify = issueEmailVerification(user);
            auditService.record(user.getId(), null, "USER_REGISTERED", "USER", String.valueOf(user.getId()), null);
            UserProfileResponse profile = toUserProfileResponse(user, loadAccess(user));
            return new RegisterResponse(profile, mailService.isEnabled() ? null : rawVerify);
        } catch (DataIntegrityViolationException ex) {
            throw ApiException.conflict("EMAIL_ALREADY_EXISTS", "Email already registered");
        }
    }

    /**
     * Verifies an email using an atomically consumed one-time token.
     */
    @Transactional
    public void verifyEmail(String rawToken) {
        String tokenHash = TokenCrypto.sha256(rawToken);

        EmailVerificationToken token = emailVerificationTokenRepository
                .findByTokenHash(tokenHash)
                .orElseThrow(() -> ApiException.unauthorized("INVALID_TOKEN", "Invalid or expired verification token"));

        // Capture the user ID before the bulk update clears the persistence context.
        Long userId = token.getUserId();

        // The database decides whether this token can still be consumed.
        int consumed = emailVerificationTokenRepository.consumeIfUsable(tokenHash, Instant.now());

        if (consumed != 1) {
            throw ApiException.unauthorized("INVALID_TOKEN", "Invalid or expired verification token");
        }

        User user = userRepository.findById(userId)
                .orElseThrow(() -> ApiException.unauthorized("INVALID_TOKEN", "Invalid or expired verification token"));
        user.markEmailVerified();
        auditService.record(user.getId(), null, "EMAIL_VERIFIED", "USER", String.valueOf(user.getId()), null);
    }

    @Transactional
    public DevTokenResponse resendVerification(String email) {
        String message = "If the email exists and is unverified, a verification link was sent";
        String normalized = normalizeEmail(email);
        return userRepository.findByEmail(normalized)
                .filter(User::isActive)
                .filter(user -> !user.isEmailVerified())
                .map(user -> {
                    String raw = issueEmailVerification(user);
                    return new DevTokenResponse(message, mailService.isEnabled() ? null : raw);
                })
                .orElseGet(() -> new DevTokenResponse(message, null));
    }

    /** Password login → new refresh-token family. Success and failure are audited without PII. */
    @Transactional(noRollbackFor = ApiException.class)
    public AuthenticationResponse login(String email, String password) {
        String normalized = normalizeEmail(email);
        User user = userRepository.findByEmail(normalized).orElse(null);
        if (user == null) {
            auditService.recordFailure(null, "LOGIN_FAILURE", "USER", null, "reason=UNKNOWN_ACCOUNT");
            throw ApiException.unauthorized("INVALID_CREDENTIALS", "Invalid email or password");
        }

        if (!user.isActive() || !passwordEncoder.matches(password, user.getPasswordHash())) {
            auditService.recordFailure(user.getId(), "LOGIN_FAILURE", "USER", String.valueOf(user.getId()), "reason=BAD_CREDENTIALS");
            throw ApiException.unauthorized("INVALID_CREDENTIALS", "Invalid email or password");
        }

        if (!user.isEmailVerified()) {
            auditService.recordFailure(user.getId(), "LOGIN_FAILURE", "USER", String.valueOf(user.getId()), "reason=EMAIL_NOT_VERIFIED");
            throw ApiException.unauthorized("EMAIL_NOT_VERIFIED", "Verify your email before login");
        }

        AccessContext access = loadAccess(user);
        if (access.customerStatus() != null && CustomerStatus.valueOf(access.customerStatus()).deniesLogin()) {
            auditService.recordFailure(user.getId(), "LOGIN_FAILURE", "USER", String.valueOf(user.getId()),
                    "reason=CUSTOMER_" + access.customerStatus());
            throw ApiException.forbidden("ACCOUNT_BLOCKED", "This account is blocked or closed");
        }

        user.recordLogin();
        AuthenticationResponse tokens = issueTokens(user, access, UUID.randomUUID().toString());
        auditService.record(user.getId(), null, "LOGIN_SUCCESS", "USER", String.valueOf(user.getId()), null);
        return tokens;
    }

    /**
     * Rotates a refresh token exactly once and issues its successor in the same family.
     *
     * <p>The conditional UPDATE is the authoritative check. When it fails for a token that was
     * already rotated, the token is being replayed (stolen or duplicated): the whole family is revoked
     * so neither the attacker nor the victim can continue that session.
     */
    @Transactional(noRollbackFor = ApiException.class)
    public AuthenticationResponse refresh(String rawRefreshToken) {
        String tokenHash = TokenCrypto.sha256(rawRefreshToken);

        RefreshToken stored = refreshTokenRepository.findByTokenHash(tokenHash)
                .orElseThrow(() -> ApiException.unauthorized("INVALID_TOKEN", "Invalid refresh token"));
        Long userId = stored.getUserId();
        String familyId = stored.getFamilyId();

        int consumed = refreshTokenRepository.consumeIfUsable(tokenHash, Instant.now());
        if (consumed != 1) {
            // Re-read: the bulk update cleared the persistence context and another request may have won.
            boolean reused = refreshTokenRepository.findByTokenHash(tokenHash)
                    .map(RefreshToken::isUsed)
                    .orElse(false);
            if (reused) {
                int revoked = refreshTokenRepository.revokeFamily(familyId);
                auditService.recordFailure(userId, "REFRESH_TOKEN_REUSE_DETECTED", "REFRESH_FAMILY", familyId,
                        "revokedTokens=" + revoked);
                log.warn("Refresh token reuse detected userId={} familyId={} revokedTokens={}", userId, familyId, revoked);
                throw ApiException.unauthorized("REFRESH_TOKEN_REUSED", "Refresh token was already used; session revoked");
            }
            throw ApiException.unauthorized("INVALID_TOKEN", "Invalid refresh token");
        }

        User user = userRepository.findById(userId)
                .orElseThrow(() -> ApiException.unauthorized("INVALID_TOKEN", "Invalid refresh token"));
        AccessContext access = loadAccess(user);
        boolean customerDenied = access.customerStatus() != null
                && CustomerStatus.valueOf(access.customerStatus()).deniesLogin();
        if (!user.isActive() || !user.isEmailVerified() || customerDenied) {
            refreshTokenRepository.revokeFamily(familyId);
            throw ApiException.unauthorized("INVALID_TOKEN", "Invalid refresh token");
        }
        return issueTokens(user, access, familyId);
    }

    /** Revokes the whole session family of the presented token. Idempotent for unknown tokens. */
    @Transactional
    public void logout(String rawRefreshToken) {
        refreshTokenRepository.findByTokenHash(TokenCrypto.sha256(rawRefreshToken))
                .ifPresent(token -> {
                    Long userId = token.getUserId();
                    String familyId = token.getFamilyId();
                    refreshTokenRepository.revokeFamily(familyId);
                    auditService.record(userId, null, "LOGOUT", "REFRESH_FAMILY", familyId, null);
                });
    }

    @Transactional
    public DevTokenResponse forgotPassword(String email) {
        String message = "If the email exists, a reset link was sent";
        String normalized = normalizeEmail(email);
        return userRepository.findByEmail(normalized)
                .filter(User::isActive)
                .map(user -> {
                    String rawResetToken = TokenCrypto.newRawToken();
                    passwordResetTokenRepository.save(new PasswordResetToken(user.getId(), TokenCrypto.sha256(rawResetToken), Instant.now().plusMillis(passwordResetExpirationMs)));
                    mailService.send(
                            user.getEmail(),
                            "FinFlow password reset",
                            """
                            You requested a FinFlow password reset.

                            Paste this reset token into Postman (Auth → Reset Password)
                            or your client reset-password API:

                            %s

                            If you did not request this, ignore this message.
                            """.formatted(rawResetToken).stripIndent().trim()
                    );

                    return new DevTokenResponse(message, mailService.isEnabled() ? null : rawResetToken);
                })
                .orElseGet(() -> new DevTokenResponse(message, null));
    }

    /**
     * Resets a password using an atomically consumed one-time token.
     *
     * Token consumption, password update, refresh-token revocation and audit recording participate in the same transaction.
     */
    @Transactional
    public void resetPassword(String rawResetToken, String newPassword) {
        String tokenHash = TokenCrypto.sha256(rawResetToken);

        PasswordResetToken token = passwordResetTokenRepository
                .findByTokenHash(tokenHash)
                .orElseThrow(() -> ApiException.unauthorized("INVALID_TOKEN", "Invalid or expired reset token"));

        // Capture the user ID before the bulk update clears the persistence context.
        Long userId = token.getUserId();
        int consumed = passwordResetTokenRepository.consumeIfUsable(tokenHash, Instant.now());
        if (consumed != 1) {
            throw ApiException.unauthorized("INVALID_TOKEN", "Invalid or expired reset token");
        }

        User user = userRepository.findById(userId)
                .orElseThrow(() -> ApiException.unauthorized("INVALID_TOKEN", "Invalid or expired reset token"));

        user.changePassword(passwordEncoder.encode(newPassword));
        refreshTokenRepository.revokeAllForUser(user.getId());
        auditService.record(user.getId(), null, "PASSWORD_RESET", "USER", String.valueOf(user.getId()), null);
    }

    @Transactional
    public void changePassword(Long userId, String currentPassword, String newPassword) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> ApiException.notFound("USER_NOT_FOUND", "User not found: " + userId));

        if (!passwordEncoder.matches(currentPassword, user.getPasswordHash())) {
            throw ApiException.unauthorized("INVALID_CREDENTIALS", "Current password is incorrect");
        }
        user.changePassword(passwordEncoder.encode(newPassword));
        refreshTokenRepository.revokeAllForUser(userId);
        auditService.record(userId, null, "PASSWORD_CHANGED", "USER", String.valueOf(userId), null);
    }

    @Transactional(readOnly = true)
    public UserProfileResponse getMe(Long userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> ApiException.notFound("USER_NOT_FOUND", "User not found: " + userId));
        return toUserProfileResponse(user, loadAccess(user));
    }

    /**
     * Creates and persists a one-time email verification token. Only its hash is stored in the database.
     */
    private String issueEmailVerification(User user) {
        String rawVerificationToken = TokenCrypto.newRawToken();

        emailVerificationTokenRepository.save(new EmailVerificationToken(user.getId(), TokenCrypto.sha256(rawVerificationToken), Instant.now().plusMillis(emailVerificationExpirationMs)));
        mailService.send(user.getEmail(),
                "Verify your FinFlow email",
                """
                Welcome to FinFlow.

                Confirm this email address by pasting the verification token into Postman
                (Identity → Auth → Verify Email), or your client verify-email API:

                %s

                If you did not register, ignore this message.
                """.formatted(rawVerificationToken).stripIndent().trim());
        return rawVerificationToken;
    }

    /**
     * Creates a short-lived access JWT and a persisted opaque refresh token in {@code familyId}.
     * The database stores only the SHA-256 hash of the refresh token.
     */
    private AuthenticationResponse issueTokens(User user, AccessContext access, String familyId) {
        String accessJwt = jwtService.createAccessToken(new AccessTokenClaims(
                user.getId(), user.getEmail(), access.roles(), access.permissions(), access.orgIds(), access.customerStatus()));
        String rawRefreshToken = TokenCrypto.newRawToken();

        refreshTokenRepository.save(new RefreshToken(user.getId(), TokenCrypto.sha256(rawRefreshToken), familyId,
                Instant.now().plusMillis(refreshExpirationMs)));

        return new AuthenticationResponse(
                accessJwt,
                rawRefreshToken,
                "Bearer",
                jwtService.getAccessExpirationSeconds(),
                user.getId(),
                user.getEmail(),
                access.orgIds(),
                access.permissions(),
                access.roles(),
                access.customerStatus()
        );
    }

    /**
     * Platform roles (user_roles) + active merchant-org memberships → permissions;
     * customer status from the customer profile (absent for staff).
     */
    private AccessContext loadAccess(User user) {
        List<PlatformRole> roles = roleService.rolesOf(user.getId());
        List<Membership> memberships = membershipRepository.findByUserIdAndStatus(user.getId(), MembershipStatus.ACTIVE);
        List<Long> orgIds = memberships.stream().map(Membership::getOrgId).distinct().toList();
        List<OrgRole> orgRoles = memberships.stream().map(Membership::getRole).distinct().toList();
        List<String> permissions = permissionResolver.resolve(roles, orgRoles);
        String customerStatus = customerService.findStatus(user.getId()).map(Enum::name).orElse(null);
        return new AccessContext(roles.stream().map(Enum::name).toList(), permissions, orgIds, customerStatus);
    }

    private static String normalizeEmail(String email) {
        if (email == null || email.isBlank()) {
            throw new IllegalArgumentException("Email is required");
        }
        return email.trim().toLowerCase(Locale.ROOT);
    }

    private static UserProfileResponse toUserProfileResponse(User user, AccessContext access) {
        return new UserProfileResponse(user.getId(), user.getEmail(), user.getStatus(), user.isEmailVerified(), user.getCreatedAt(),
                access.orgIds(), access.permissions(), access.roles(), access.customerStatus());
    }

    private record AccessContext(List<String> roles, List<String> permissions, List<Long> orgIds, String customerStatus) {
    }
}
