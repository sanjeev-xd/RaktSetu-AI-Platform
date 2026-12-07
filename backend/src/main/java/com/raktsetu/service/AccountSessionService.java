package com.raktsetu.service;

import com.raktsetu.entity.AccountSecurityState;
import com.raktsetu.entity.User;
import com.raktsetu.repository.AccountSecurityStateRepository;
import com.raktsetu.repository.AccountDeletionRepository;
import com.raktsetu.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;
import java.util.UUID;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Map;

@Service
public class AccountSessionService {
    private final UserRepository users;
    private final AccountSecurityStateRepository states;
    private final AccountDeletionRepository deletions;

    public AccountSessionService(UserRepository users, AccountSecurityStateRepository states,
                                 AccountDeletionRepository deletions) {
        this.users = users;
        this.states = states;
        this.deletions = deletions;
    }

    public long version(UUID userId) {
        return states.findById(userId).map(AccountSecurityState::version).orElse(1L);
    }

    public boolean isDeletionRestricted(UUID id) {
        return deletions.existsByUserIdAndState(id, com.raktsetu.entity.AccountDeletionRequest.State.RECOVERY_PERIOD);
    }

    public boolean operational(User user) {
        return user.isEnabled() && !isDeletionRestricted(user.getId());
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Map<UUID, User> lockAccounts(Collection<UUID> ids) {
        var locked = new LinkedHashMap<UUID, User>();
        ids.stream().distinct().sorted(Comparator.comparing(UUID::toString)).forEach(id ->
                users.findByIdForNotificationUpdate(id).ifPresent(user -> locked.put(id, user)));
        return locked;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void invalidate(UUID userId) {
        users.findByIdForNotificationUpdate(userId).orElseThrow();
        Instant now = Instant.now();
        var existing = states.findById(userId);
        if (existing.isPresent()) {
            existing.get().invalidate(now);
        } else {
            states.save(new AccountSecurityState(userId, now));
        }
    }
}
