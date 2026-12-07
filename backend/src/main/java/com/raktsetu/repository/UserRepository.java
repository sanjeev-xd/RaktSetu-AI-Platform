package com.raktsetu.repository;

import com.raktsetu.entity.User;
import com.raktsetu.enums.UserRole;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.UUID;
import java.util.Optional;

public interface UserRepository extends JpaRepository<User, UUID>, JpaSpecificationExecutor<User> {
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select u from User u where u.id = :id")
    Optional<User> findByIdForNotificationUpdate(@org.springframework.data.repository.query.Param("id") UUID id);
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select u from User u where u.email = :email")
    Optional<User> findByEmailForUpdate(@org.springframework.data.repository.query.Param("email") String email);

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select u from User u where u.role = :role order by u.id")
    java.util.List<User> findAllByRoleForUpdate(@org.springframework.data.repository.query.Param("role") UserRole role);
    @org.springframework.data.jpa.repository.Query("select u.role from User u where u.id = :id")
    Optional<UserRole> findRoleById(@org.springframework.data.repository.query.Param("id") UUID id);
    Optional<User> findByEmail(String email);
    boolean existsByEmail(String email);
    boolean existsByEmailAndRoleAndEnabledTrue(String email, UserRole role);
    boolean existsByPhone(String phone);
    boolean existsByRole(UserRole role);
    long countByRole(UserRole role);
    Page<User> findAllByRole(UserRole role, Pageable pageable);
    Page<User> findAllByEnabled(boolean enabled, Pageable pageable);
    Page<User> findAllByRoleAndEnabled(UserRole role, boolean enabled, Pageable pageable);
    java.util.List<User> findAllByRoleAndEnabled(UserRole role, boolean enabled);
    long countByRoleAndEnabled(UserRole role, boolean enabled);
}
