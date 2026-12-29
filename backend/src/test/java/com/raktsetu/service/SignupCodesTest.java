package com.raktsetu.service;

import java.time.Instant;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import org.springframework.web.server.ResponseStatusException;

class SignupCodesTest {
    final SignupCodes codes = new SignupCodes();
    final Instant now = Instant.now();
    final String address="user@example.test";
    @Test void singleUseAndBoundToEmail() {
        String code=codes.reserve(address,now);
        assertFalse(codes.consume("other@example.test",code,now));
        assertTrue(codes.consume(address,code,now));
        assertFalse(codes.consume(address,code,now));
    }
    @Test void expiresAndLocks() {
        String code=codes.reserve(address,now);
        assertThrows(ResponseStatusException.class,()->codes.reserve(address,now));
        for(int i=0;i<5;i++) assertFalse(codes.consume(address,"00000000",now));
        assertFalse(codes.consume(address,code,now));
        String next=codes.reserve(address,now.plusSeconds(60));
        assertFalse(codes.consume(address,next,now.plusSeconds(660)));
    }
    @Test void freeBudgetAndMissingSender() {
        assertThrows(ResponseStatusException.class,()->codes.send(address));
        for(int i=0;i<250;i++) codes.reserve(i+address,now);
        assertThrows(ResponseStatusException.class,()->codes.reserve(address,now));
    }
}
