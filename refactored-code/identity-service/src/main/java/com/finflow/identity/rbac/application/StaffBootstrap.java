package com.finflow.identity.rbac.application;

import com.finflow.identity.auth.domain.User;
import com.finflow.identity.auth.persistence.UserRepository;
import com.finflow.identity.common.Masking;
import com.finflow.identity.organization.audit.application.AuditService;
import com.finflow.identity.rbac.domain.PlatformRole;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Locale;

/**
 * Seeds staff accounts from the environment on startup — only when both email and password are set
 * ({@code BOOTSTRAP_ADMIN_EMAIL/PASSWORD}, {@code BOOTSTRAP_EMPLOYEE_EMAIL/PASSWORD}). No password is ever
 * hard-coded or logged. Existing users keep their password and just receive the role.
 */
@Slf4j
@Component
public class StaffBootstrap implements ApplicationRunner {

    static final int MIN_PASSWORD_LENGTH = 12;

    private final UserRepository userRepository;
    private final RoleService roleService;
    private final AuditService auditService;
    private final PasswordEncoder passwordEncoder;
    private final TransactionTemplate transactionTemplate;
    private final String adminEmail;
    private final String adminPassword;
    private final String employeeEmail;
    private final String employeePassword;

    public StaffBootstrap(
            UserRepository userRepository,
            RoleService roleService,
            AuditService auditService,
            PasswordEncoder passwordEncoder,
            PlatformTransactionManager transactionManager,
            @Value("${identity.bootstrap.admin-email:}") String adminEmail,
            @Value("${identity.bootstrap.admin-password:}") String adminPassword,
            @Value("${identity.bootstrap.employee-email:}") String employeeEmail,
            @Value("${identity.bootstrap.employee-password:}") String employeePassword
    ) {
        this.userRepository = userRepository;
        this.roleService = roleService;
        this.auditService = auditService;
        this.passwordEncoder = passwordEncoder;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.adminEmail = adminEmail;
        this.adminPassword = adminPassword;
        this.employeeEmail = employeeEmail;
        this.employeePassword = employeePassword;
    }

    @Override
    public void run(ApplicationArguments args) {
        seed(adminEmail, adminPassword, PlatformRole.ADMIN);
        seed(employeeEmail, employeePassword, PlatformRole.BANK_EMPLOYEE);
    }

    void seed(String email, String password, PlatformRole role) {
        if (email == null || email.isBlank() || password == null || password.isBlank()) {
            return;
        }
        if (password.length() < MIN_PASSWORD_LENGTH) {
            throw new IllegalStateException("Bootstrap " + role + " password must be at least " + MIN_PASSWORD_LENGTH + " characters");
        }
        String normalized = email.trim().toLowerCase(Locale.ROOT);
        transactionTemplate.executeWithoutResult(status -> {
            User user = userRepository.findByEmail(normalized)
                    .orElseGet(() -> userRepository.save(User.createVerified(normalized, passwordEncoder.encode(password))));
            if (roleService.ensureRole(user.getId(), role)) {
                auditService.record(null, null, "STAFF_BOOTSTRAPPED", "USER", String.valueOf(user.getId()), "role=" + role);
                log.info("Bootstrap granted role={} to {}", role, Masking.email(normalized));
            }
        });
    }
}
