package com.raktsetu.service;

import com.raktsetu.dto.response.NotificationResponse;
import com.raktsetu.entity.User;
import com.raktsetu.entity.UserNotification;
import com.raktsetu.enums.NotificationType;
import com.raktsetu.enums.NotificationCategory;
import jakarta.persistence.EntityManager;
import org.springframework.jdbc.core.JdbcTemplate;
import com.raktsetu.repository.UserNotificationRepository;
import com.raktsetu.repository.UserRepository;
import com.raktsetu.enums.UserRole;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

@Service
public class NotificationService {
    private final UserNotificationRepository notificationRepository;
    private final UserRepository userRepository;
    private final NotificationPreferenceService preferences;
    private final JdbcTemplate jdbc;
    private final EntityManager entityManager;
    private final AccountSessionService sessions;
    public NotificationService(UserNotificationRepository notificationRepository, UserRepository userRepository,
                               NotificationPreferenceService preferences, JdbcTemplate jdbc, EntityManager entityManager, AccountSessionService sessions) {
        this.notificationRepository = notificationRepository; this.userRepository=userRepository;
        this.preferences = preferences;
        this.jdbc = jdbc;
        this.entityManager = entityManager;
        this.sessions = sessions;
    }

    @Transactional(readOnly = true)
    public List<NotificationResponse> list(UUID recipientId) {
        return notificationRepository.findAllByRecipient_IdOrderByCreatedAtDesc(recipientId).stream()
                .map(this::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public long unreadCount(UUID recipientId) {
        return notificationRepository.countByRecipient_IdAndReadFalse(recipientId);
    }

    @Transactional
    public NotificationResponse markRead(UUID recipientId, UUID notificationId) {
        UserNotification notification = notificationRepository.findByIdAndRecipient_Id(notificationId, recipientId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Notification not found"));
        notification.markRead();
        return toResponse(notificationRepository.save(notification));
    }

    @Transactional
    public long markAllRead(UUID recipientId) {
        return notificationRepository.markAllReadByRecipientId(recipientId);
    }

    /** Called by business services in their transaction; event_key and its unique constraint make retries idempotent. */
    @Transactional
    public void publish(User recipient, String title, String message, NotificationType type,
                        String relatedRequestId, String eventKey) {
        NotificationCategory category = NotificationCategory.forType(type);
        if (!category.mandatory() && !sessions.operational(recipient)) return;
        entityManager.flush();
        var createdAt = java.time.OffsetDateTime.now(java.time.ZoneOffset.UTC);
        if (!category.mandatory()) {
            boolean suppressed = !preferences.enabled(recipient, category);
            int claimed = jdbc.update("""
                    INSERT INTO notification_delivery_receipts (event_key, recipient_user_id, created_at, suppressed)
                    VALUES (?, ?, ?, ?) ON CONFLICT DO NOTHING
                    """, eventKey, recipient.getId(), createdAt, suppressed);
            if (claimed == 0 || suppressed) return;
        }
        jdbc.update("""
                INSERT INTO user_notifications
                    (id, recipient_user_id, title, message, type, related_request_id, is_read, created_at, event_key)
                VALUES (?, ?, ?, ?, ?, ?, FALSE, ?, ?) ON CONFLICT DO NOTHING
                """, UUID.randomUUID(), recipient.getId(), title, message, type.name(), relatedRequestId, createdAt, eventKey);
    }

    @Transactional
    public void publishToAdmins(String title,String message,String eventKey) {
        for(User admin:userRepository.findAllByRoleAndEnabled(UserRole.ADMIN,true))
            publish(admin,title,message,NotificationType.ADMIN_PLATFORM_EVENT,null,eventKey+":"+admin.getId());
    }

    private NotificationResponse toResponse(UserNotification notification) {
        return new NotificationResponse(notification.getId(), notification.getRecipient().getId(),
                notification.getTitle(), notification.getMessage(), notification.getType(),
                notification.getRelatedRequestId(), notification.isRead(), notification.getCreatedAt());
    }
}
