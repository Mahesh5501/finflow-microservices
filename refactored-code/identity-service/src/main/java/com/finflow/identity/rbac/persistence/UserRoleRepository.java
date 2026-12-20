package com.finflow.identity.rbac.persistence;

import com.finflow.identity.rbac.domain.PlatformRole;
import com.finflow.identity.rbac.domain.UserRole;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface UserRoleRepository extends JpaRepository<UserRole, Long> {

    List<UserRole> findByUserIdOrderByRoleAsc(Long userId);

    Optional<UserRole> findByUserIdAndRole(Long userId, PlatformRole role);

    boolean existsByUserIdAndRole(Long userId, PlatformRole role);

    long countByRole(PlatformRole role);
}
