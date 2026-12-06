package com.raktsetu.security;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
public class AccountRecoveryLimiter {
    private static final long WINDOW = Duration.ofMinutes(10).toNanos();
    private static final int MAX_KEYS = 10_000;
    private final Map<String, Integer> attempts = new HashMap<>();
    private long windowStarted = System.nanoTime();

    public synchronized void acquire(String identifier, String address) {
        long now = System.nanoTime();
        if (now - windowStarted >= WINDOW) {
            attempts.clear();
            windowStarted = now;
        }
        String accountKey = "account:" + identifier;
        String addressKey = "client:" + address;
        int newKeys = (attempts.containsKey(accountKey) ? 0 : 1) + (attempts.containsKey(addressKey) ? 0 : 1);
        if (attempts.size() + newKeys > MAX_KEYS || attempts.getOrDefault(accountKey, 0) >= 10
                || attempts.getOrDefault(addressKey, 0) >= 40) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Try again later");
        }
        attempts.merge(accountKey, 1, Integer::sum);
        attempts.merge(addressKey, 1, Integer::sum);
    }
}
