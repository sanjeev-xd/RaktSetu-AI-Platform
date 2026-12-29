package com.raktsetu.service;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

@Service
public class SignupCodes {
    private record Challenge(String code, Instant sent, int attempts) {}
    private final Map<String,Challenge> pending = new HashMap<>();
    private final Deque<Instant> sends = new ArrayDeque<>();
    private final SecureRandom random = new SecureRandom();
    @Value("${BREVO_API_KEY:}") private String key="";
    @Value("${SIGNUP_SENDER_EMAIL:}") private String sender="";

    synchronized String reserve(String email, Instant now) {
        pending.values().removeIf(c -> !c.sent.plusSeconds(600).isAfter(now));
        while (!sends.isEmpty() && !sends.peek().plusSeconds(86400).isAfter(now)) sends.remove();
        Challenge previous = pending.get(email);
        if (sends.size() >= 250 || previous != null && previous.sent.plusSeconds(60).isAfter(now))
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS);
        String code = Integer.toString(10000000 + random.nextInt(90000000));
        pending.put(email, new Challenge(code, now, 0));
        sends.add(now);
        return code;
    }

    public void send(String email) {
        if (key.isBlank() || sender.isBlank()) throw unavailable();
        String code = reserve(email, Instant.now());
        try {
            var factory = new org.springframework.http.client.SimpleClientHttpRequestFactory();
            factory.setConnectTimeout(4000);
            factory.setReadTimeout(6000);
            RestClient.builder().requestFactory(factory).build().post()
                .uri("https://api.brevo.com/v3/smtp/email").header("api-key", key)
                .body(Map.of("sender", Map.of("email",sender,"name","RaktSetu"),
                    "to",List.of(Map.of("email",email)), "subject","Verify your RaktSetu email",
                    "textContent","Your code is " + code + ". It expires in 10 minutes. If you did not request it, ignore this email."))
                .retrieve().toBodilessEntity();
        } catch (RuntimeException failure) {
            synchronized (this) {
                pending.computeIfPresent(email,(k,c) -> c.code.equals(code) ? new Challenge("",c.sent,5) : c);
            }
            throw unavailable();
        }
    }

    private ResponseStatusException unavailable() {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Email verification unavailable");
    }

    synchronized boolean consume(String email, String code, Instant now) {
        Challenge c = pending.get(email);
        if (c == null || c.attempts >= 5 || !c.sent.plusSeconds(600).isAfter(now)) return false;
        if (!c.code.equals(code)) {
            pending.put(email,new Challenge(c.code,c.sent,c.attempts+1));
            return false;
        }
        pending.remove(email);
        return true;
    }
}
