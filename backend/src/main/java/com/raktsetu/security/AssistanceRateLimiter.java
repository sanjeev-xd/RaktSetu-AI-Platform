package com.raktsetu.security;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.function.LongSupplier;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** Per-operation, single-instance limits. Full maps fail closed until the window resets. */
public final class AssistanceRateLimiter {
    private static final long WINDOW = Duration.ofMinutes(10).toNanos();
    private static final int MAX_CLIENTS = 10_000;
    private final int limit;
    private final LongSupplier clock;
    private final Map<String, Integer> clients = new HashMap<>();
    private long started;

    public AssistanceRateLimiter(int limit) {
        this(limit, System::nanoTime);
    }

    AssistanceRateLimiter(int limit, LongSupplier clock) {
        this.limit = limit;
        this.clock = clock;
        started = clock.getAsLong();
    }

    public synchronized void acquire(String remoteAddress) {
        long now = clock.getAsLong();
        if (now - started >= WINDOW) {
            clients.clear();
            started = now;
        }
        int used = clients.getOrDefault(remoteAddress, 0);
        if (used >= limit || (used == 0 && clients.size() >= MAX_CLIENTS)) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Try again later");
        }
        clients.put(remoteAddress, used + 1);
    }
}
