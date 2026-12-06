package com.raktsetu.entity;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "admin_audit_logs", indexes = {
        @Index(name = "ix_admin_audit_logs_timestamp", columnList = "action_timestamp"),
        @Index(name = "ix_admin_audit_logs_admin_timestamp", columnList = "admin_user_id, action_timestamp"),
        @Index(name = "ix_admin_audit_logs_target", columnList = "target_entity_type, target_entity_id")
})
public class AdminAuditLog {
    @Id private UUID id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "admin_user_id", nullable = false) private User admin;
    @Column(nullable = false, length = 100) private String action;
    @Column(name = "target_entity_type", nullable = false, length = 50) private String targetEntityType;
    @Column(name = "target_entity_id", nullable = false, length = 100) private String targetEntityId;
    @Column(name = "action_timestamp", nullable = false) private Instant actionTimestamp;
    @Column(name = "action_result", nullable = false, length = 20) private String actionResult;
    @Column(length = 500) private String reason;
    @Column(length = 1000) private String metadata;

    protected AdminAuditLog() {}
    public AdminAuditLog(User admin, String action, String targetEntityType, String targetEntityId,
                         String actionResult, String reason, String metadata) {
        this.id = UUID.randomUUID(); this.admin = admin; this.action = action;
        this.targetEntityType = targetEntityType; this.targetEntityId = targetEntityId;
        this.actionResult = actionResult; this.reason = reason; this.metadata = metadata;
        this.actionTimestamp = Instant.now();
    }
    public UUID getId() { return id; }
    public User getAdmin() { return admin; }
    public String getAction() { return action; }
    public String getTargetEntityType() { return targetEntityType; }
    public String getTargetEntityId() { return targetEntityId; }
    public Instant getActionTimestamp() { return actionTimestamp; }
    public String getActionResult() { return actionResult; }
    public String getReason() { return reason; }
    public String getMetadata() { return metadata; }
}
