package com.raktsetu.repository;

import com.raktsetu.entity.NotificationPreference;
import com.raktsetu.enums.NotificationCategory;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface NotificationPreferenceRepository extends JpaRepository<NotificationPreference, UUID> {
    List<NotificationPreference> findByUser_IdAndChannel(UUID id, String channel);
    Optional<NotificationPreference> findByUser_IdAndCategoryAndChannel(UUID id, NotificationCategory category, String channel);
}
