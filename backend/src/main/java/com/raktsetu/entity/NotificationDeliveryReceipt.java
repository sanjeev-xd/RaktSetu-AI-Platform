package com.raktsetu.entity;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "notification_delivery_receipts")
public class NotificationDeliveryReceipt {
    @Id
    @Column(name = "event_key", length = 160)
    private String eventKey;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @org.hibernate.annotations.OnDelete(action = org.hibernate.annotations.OnDeleteAction.CASCADE)
    @JoinColumn(name = "recipient_user_id", nullable = false)
    private User recipient;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
    @Column(nullable = false)
    private boolean suppressed;

    protected NotificationDeliveryReceipt() {}
}
