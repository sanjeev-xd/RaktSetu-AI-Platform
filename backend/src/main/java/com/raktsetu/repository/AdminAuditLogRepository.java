package com.raktsetu.repository;

import com.raktsetu.entity.AdminAuditLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import java.util.UUID;

public interface AdminAuditLogRepository extends JpaRepository<AdminAuditLog, UUID>, JpaSpecificationExecutor<AdminAuditLog> {
    @org.springframework.data.jpa.repository.EntityGraph(attributePaths="admin")
    org.springframework.data.domain.Page<AdminAuditLog> findAll(org.springframework.data.jpa.domain.Specification<AdminAuditLog> spec,org.springframework.data.domain.Pageable pageable);
}
