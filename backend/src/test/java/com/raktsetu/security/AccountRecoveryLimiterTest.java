package com.raktsetu.security;

import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

class AccountRecoveryLimiterTest {
    @Test
    void alternatingClientAddressesDoesNotBypassTheAccountLimit() {
        var limiter = new AccountRecoveryLimiter();
        for (int i = 0; i < 10; i++) limiter.acquire("synthetic", "client-" + i);
        assertEquals(429, assertThrows(ResponseStatusException.class,
                () -> limiter.acquire("synthetic", "different-client")).getStatusCode().value());
    }

    @Test
    void alternatingAccountIdentifiersDoesNotBypassTheClientLimit() {
        var limiter = new AccountRecoveryLimiter();
        for (int i = 0; i < 40; i++) limiter.acquire("synthetic-" + i, "same-client");
        assertEquals(429, assertThrows(ResponseStatusException.class,
                () -> limiter.acquire("another-synthetic", "same-client")).getStatusCode().value());
    }
}
