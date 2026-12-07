package com.raktsetu.repository;

import com.raktsetu.entity.UserNotification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface UserNotificationRepository extends JpaRepository<UserNotification, UUID> {
    List<UserNotification> findAllByRecipient_IdOrderByCreatedAtDesc(UUID recipientId);
    Optional<UserNotification> findByIdAndRecipient_Id(UUID id, UUID recipientId);
    long countByRecipient_IdAndReadFalse(UUID recipientId);
    boolean existsByEventKey(String eventKey);
    @Modifying(clearAutomatically = true)
    @Query("update UserNotification n set n.read = true where n.recipient.id = :recipientId and n.read = false")
    int markAllReadByRecipientId(@Param("recipientId") UUID recipientId);
}
