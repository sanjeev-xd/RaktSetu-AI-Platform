package com.raktsetu.service;

import com.raktsetu.entity.NotificationPreference;
import com.raktsetu.entity.User;
import com.raktsetu.enums.NotificationCategory;
import com.raktsetu.repository.NotificationPreferenceRepository;
import com.raktsetu.repository.UserRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class NotificationPreferenceService {
    private static final String IN_APP = "IN_APP";
    private final NotificationPreferenceRepository preferences;
    private final UserRepository users;
    private final AccountSessionService sessions;

    public NotificationPreferenceService(NotificationPreferenceRepository preferences, UserRepository users,
                                         AccountSessionService sessions) {
        this.preferences = preferences;
        this.users = users;
        this.sessions = sessions;
    }

    @Transactional(readOnly = true)
    public Snapshot get(UUID userId) {
        User user = users.findById(userId).orElseThrow(this::missingUser);
        return snapshot(user, rows(userId));
    }

    @Transactional
    public Snapshot update(UUID userId, Update request) {
        User user = users.findByIdForNotificationUpdate(userId).orElseThrow(this::missingUser);
        if (!sessions.operational(user)) throw missingUser();
        Map<NotificationCategory, NotificationPreference> current = rows(userId);
        long revision = revision(current);
        if (request.expectedRevision() != revision) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Notification preferences changed");
        }
        Map<NotificationCategory, Boolean> changes = new EnumMap<>(NotificationCategory.class);
        for (Change change : request.changes()) {
            if (!IN_APP.equals(change.channel()) || change.category().mandatory()
                    || !change.category().appliesTo(user.getRole())
                    || changes.putIfAbsent(change.category(), change.enabled()) != null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid notification preference");
            }
        }
        for (var change : changes.entrySet()) {
            NotificationPreference row = current.computeIfAbsent(change.getKey(),
                    category -> new NotificationPreference(user, category));
            row.update(change.getValue(), revision + 1);
            preferences.save(row);
        }
        return snapshot(user, current);
    }

    public boolean enabled(User recipient, NotificationCategory category) {
        if (category.mandatory() || !category.appliesTo(recipient.getRole())) return true;
        return preferences.findByUser_IdAndCategoryAndChannel(recipient.getId(), category, IN_APP)
                .map(NotificationPreference::enabled).orElse(true);
    }

    private Map<NotificationCategory, NotificationPreference> rows(UUID id) {
        Map<NotificationCategory, NotificationPreference> rows = new EnumMap<>(NotificationCategory.class);
        preferences.findByUser_IdAndChannel(id, IN_APP).forEach(row -> rows.put(row.category(), row));
        return rows;
    }

    private long revision(Map<NotificationCategory, NotificationPreference> rows) {
        return rows.values().stream().mapToLong(NotificationPreference::revision).max().orElse(0);
    }

    private Snapshot snapshot(User user, Map<NotificationCategory, NotificationPreference> rows) {
        return new Snapshot(revision(rows), Arrays.stream(NotificationCategory.values())
                .filter(category -> category.appliesTo(user.getRole()))
                .map(category -> new Entry(category, IN_APP, category.mandatory() || !rows.containsKey(category)
                        || rows.get(category).enabled(), category.mandatory(), category.label(), category.description()))
                .toList());
    }

    private ResponseStatusException missingUser() {
        return new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Account unavailable");
    }

    public record Snapshot(long revision, List<Entry> preferences) {}
    public record Entry(NotificationCategory category, String channel, boolean enabled,
                        boolean mandatory, String label, String description) {}
    public record Update(@NotNull @PositiveOrZero Long expectedRevision,
                         @NotEmpty @Size(max = 6) List<@NotNull @Valid Change> changes) {}
    public record Change(@NotNull NotificationCategory category, @NotNull String channel, @NotNull Boolean enabled) {}
}
