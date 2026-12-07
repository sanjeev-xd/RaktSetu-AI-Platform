package com.raktsetu.security;

import java.time.Duration;
import java.util.Arrays;
import java.util.Base64;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

class AssistanceSecurityTest {
    @Test
    void contactCipherUsesRandomNonceAndAuthenticatesScope() {
        var credentials = new AssistanceCredentials(key(1), "1:" + key(2), 1, key(3));
        String contact = "Synthetic contact";
        String ciphertext = credentials.encrypt(contact, "first-hospital");
        assertNotEquals(ciphertext, credentials.encrypt(contact, "first-hospital"));
        assertEquals(contact, credentials.decrypt(ciphertext, "first-hospital"));
        assertThrows(ResponseStatusException.class, () -> credentials.decrypt(ciphertext, "different-hospital"));
        byte[] packed = Base64.getUrlDecoder().decode(ciphertext);
        packed[packed.length - 1] ^= 1;
        assertThrows(ResponseStatusException.class, () -> credentials.decrypt(
                Base64.getUrlEncoder().withoutPadding().encodeToString(packed), "first-hospital"));
    }

    @Test
    void keyConfigurationFailsClosedAndDerivationSeparatesVersionsAndPurposes() {
        var missing = new AssistanceCredentials("", "", 1, key(3));
        assertEquals(503, assertThrows(ResponseStatusException.class, missing::requireConfigured).getStatusCode().value());
        assertThrows(IllegalStateException.class, () -> new AssistanceCredentials(key(3), "1:" + key(2), 1, key(3)));
        assertThrows(IllegalStateException.class, () -> new AssistanceCredentials(key(1), "1:" + key(1), 1, key(3)));
        var credentials = new AssistanceCredentials(key(1), "1:" + key(2) + ",2:" + key(4), 2, key(3));
        String submit = Base64.getUrlEncoder().withoutPadding().encodeToString(new byte[32]);
        assertTrue(AssistanceCredentials.isCredential(submit));
        assertFalse(AssistanceCredentials.isCredential(submit.substring(0, 42) + "B"));
        assertNotEquals(credentials.trackingToken(submit, 1), credentials.trackingToken(submit, 2));
        assertNotEquals(credentials.trackingToken(submit, 2), credentials.fingerprint(submit, "payload", 2));
    }

    @Test
    void limiterRejectsExhaustedClientAndFullMapUntilWindowChanges() {
        AtomicLong clock = new AtomicLong();
        var limiter = new AssistanceRateLimiter(1, clock::get);
        for (int i = 0; i < 10_000; i++) limiter.acquire("client-" + i);
        assertEquals(429, assertThrows(ResponseStatusException.class,
                () -> limiter.acquire("client-0")).getStatusCode().value());
        assertThrows(ResponseStatusException.class, () -> limiter.acquire("overflow"));
        clock.set(Duration.ofMinutes(10).toNanos());
        assertDoesNotThrow(() -> limiter.acquire("overflow"));
    }

    private static String key(int value) {
        byte[] bytes = new byte[32];
        Arrays.fill(bytes, (byte) value);
        return Base64.getEncoder().encodeToString(bytes);
    }
}
