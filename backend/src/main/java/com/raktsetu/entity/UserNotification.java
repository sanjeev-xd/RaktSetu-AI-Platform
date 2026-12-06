package com.raktsetu.entity;

import com.raktsetu.enums.NotificationType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "user_notifications", indexes = {
        @Index(name = "ix_user_notifications_recipient_created", columnList = "recipient_user_id, created_at"),
        @Index(name = "ix_user_notifications_recipient_unread_created", columnList = "recipient_user_id, is_read, created_at")
}, uniqueConstraints = @UniqueConstraint(name = "uk_user_notifications_event_key", columnNames = "event_key"))
public class UserNotification {
    @Id
    private UUID id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "recipient_user_id", nullable = false)
    private User recipient;
    @Column(nullable = false, length = 120)
    private String title;
    @Column(nullable = false, length = 1000)
    private String message;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 40)
    private NotificationType type;
    @Column(name = "related_request_id", length = 40)
    private String relatedRequestId;
    @Column(name = "is_read", nullable = false)
    private boolean read;
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
    @Column(name = "event_key", nullable = false, length = 160, updatable = false)
    private String eventKey;

    protected UserNotification() {}
    public UserNotification(User recipient, String title, String message, NotificationType type,
                            String relatedRequestId, String eventKey) {
        this.id = UUID.randomUUID(); this.recipient = recipient; this.title = title;
        this.message = message; this.type = type; this.relatedRequestId = relatedRequestId; this.eventKey = eventKey;
    }
    @PrePersist
    void onCreate() { if (createdAt == null) createdAt = Instant.now(); }
    public void markRead() { read = true; }
    public UUID getId() { return id; }
    public User getRecipient() { return recipient; }
    public String getTitle() { return title; }
    public String getMessage() { return message; }
    public NotificationType getType() { return type; }
    public String getRelatedRequestId() { return relatedRequestId; }
    public boolean isRead() { return read; }
    public Instant getCreatedAt() { return createdAt; }
    public String getEventKey() { return eventKey; }
}
