package com.raktsetu.entity;

import com.raktsetu.enums.NotificationCategory;
import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "notification_preferences", uniqueConstraints =
        @UniqueConstraint(name = "uq_notification_preference", columnNames = {"user_id", "category", "channel"}))
public class NotificationPreference {
    @Id private UUID id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @org.hibernate.annotations.OnDelete(action = org.hibernate.annotations.OnDeleteAction.CASCADE)
    @JoinColumn(name = "user_id", nullable = false, updatable = false)
    private User user;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32, updatable = false)
    private NotificationCategory category;
    @Column(nullable = false, length = 16, updatable = false)
    private String channel;
    @Column(nullable = false)
    private boolean enabled;
    @Column(nullable = false)
    private long revision;
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected NotificationPreference() {}

    public NotificationPreference(User user, NotificationCategory category) {
        this.id = UUID.randomUUID();
        this.user = user;
        this.category = category;
        this.channel = "IN_APP";
        this.createdAt = Instant.now();
    }

    public void update(boolean enabled, long revision) {
        this.enabled = enabled;
        this.revision = revision;
        this.updatedAt = Instant.now();
    }

    public NotificationCategory category() { return category; }
    public boolean enabled() { return enabled; }
    public long revision() { return revision; }
}
