package com.raktsetu.service;

import com.raktsetu.entity.AccountSecurityState;
import com.raktsetu.entity.User;
import com.raktsetu.enums.UserRole;
import com.raktsetu.repository.AccountSecurityStateRepository;
import com.raktsetu.repository.UserRepository;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AccountSessionServiceTest {
    private final UserRepository users = mock(UserRepository.class);
    private final AccountSecurityStateRepository states = mock(AccountSecurityStateRepository.class);
    private final AccountSessionService service = new AccountSessionService(users, states,
            mock(com.raktsetu.repository.AccountDeletionRepository.class));
    private final User user = new User("Fixture", "fixture@example.invalid", "0000000000", "unused", UserRole.DONOR);

    @Test
    void absentStateStartsAtOneAndFirstInvalidationPersistsTwoUnderTheAccountLock() {
        UUID id = user.getId();
        when(states.findById(id)).thenReturn(Optional.empty());
        assertEquals(1, service.version(id));
        clearInvocations(states);
        when(users.findByIdForNotificationUpdate(id)).thenReturn(Optional.of(user));

        service.invalidate(id);

        var order = inOrder(users, states);
        order.verify(users).findByIdForNotificationUpdate(id);
        order.verify(states).findById(id);
        order.verify(states).save(argThat(state -> state.version() == 2));
    }

    @Test
    void existingVersionIsIncrementedWithoutRecreatingTheRecord() {
        UUID id = user.getId();
        var state = new AccountSecurityState(id, Instant.EPOCH);
        when(users.findByIdForNotificationUpdate(id)).thenReturn(Optional.of(user));
        when(states.findById(id)).thenReturn(Optional.of(state));

        service.invalidate(id);
        service.invalidate(id);

        assertEquals(4, service.version(id));
        verify(states, never()).save(any());
    }

    @Test
    void lookupFailureIsPropagatedInsteadOfReturningTheInitialVersion() {
        when(states.findById(user.getId())).thenThrow(new DataAccessResourceFailureException("Unavailable"));
        assertThrows(DataAccessResourceFailureException.class, () -> service.version(user.getId()));
    }

    @Test
    void versionOverflowIsRejectedWithoutChangingTheVersion() throws ReflectiveOperationException {
        var state = new AccountSecurityState(user.getId(), Instant.EPOCH);
        var version = AccountSecurityState.class.getDeclaredField("authenticationVersion");
        version.setAccessible(true);
        version.setLong(state, Long.MAX_VALUE);

        assertThrows(ArithmeticException.class, () -> state.invalidate(Instant.EPOCH));
        assertEquals(Long.MAX_VALUE, state.version());
    }
}
