package com.raktsetu.service;

import java.time.Instant;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import org.springframework.web.server.ResponseStatusException;

class SignupCodesTest {
    private final org.springframework.jdbc.core.JdbcTemplate db = new org.springframework.jdbc.core.JdbcTemplate(
        new org.springframework.jdbc.datasource.DriverManagerDataSource(
            "jdbc:h2:mem:"+java.util.UUID.randomUUID()+";MODE=PostgreSQL;DB_CLOSE_DELAY=-1"));
    private final javax.crypto.SecretKey key = new javax.crypto.spec.SecretKeySpec(new byte[32],"HmacSHA256");
    private SignupCodes restart() {
        return new SignupCodes(db,new org.springframework.jdbc.datasource.DataSourceTransactionManager(db.getDataSource()),key);
    }
    static void schema(org.springframework.jdbc.core.JdbcTemplate db) {
        db.execute("CREATE SCHEMA IF NOT EXISTS pilot_meta");
        db.execute("""
            CREATE TABLE pilot_meta.signup_codes(slot integer PRIMARY KEY, sent_ms bigint,
            address_tag varchar(64), challenge_id uuid, code_tag varchar(64), attempts integer NOT NULL DEFAULT 0)
            """);
        db.execute("INSERT INTO pilot_meta.signup_codes(slot) SELECT * FROM SYSTEM_RANGE(1,250)");
    }
    @org.junit.jupiter.api.BeforeEach void setup(){ schema(db); }
    final SignupCodes codes = restart();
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
        for(int i=0;i<5;i++) assertFalse(restart().consume(address,"00000000",now));
        assertFalse(codes.consume(address,code,now));
        String next=codes.reserve(address,now.plusSeconds(60));
        assertFalse(codes.consume(address,next,now.plusSeconds(660)));
    }
    @Test void freeBudgetAndMissingSender() {
        assertThrows(ResponseStatusException.class,()->codes.send(address));
        for(int i=0;i<250;i++) codes.reserve(i+address,now);
        assertThrows(ResponseStatusException.class,()->restart().reserve(address,now));
        assertNotNull(restart().reserve(address,now.plusSeconds(86400)));
    }
    @Test void restartAndResend() {
        String first=codes.reserve(address,now);
        assertThrows(ResponseStatusException.class,()->restart().reserve(address,now.plusSeconds(59)));
        var id=db.queryForObject("SELECT challenge_id FROM pilot_meta.signup_codes WHERE slot=1",java.util.UUID.class);
        String second=restart().reserve(address,now.plusSeconds(60));
        codes.invalidateDelivery(id);
        if(!first.equals(second)) assertFalse(restart().consume(address,first,now.plusSeconds(61)));
        assertTrue(restart().consume(address,second,now.plusSeconds(61)));
        assertFalse(codes.consume(address,second,now.plusSeconds(62)));
    }
    @Test void failedDeliveryCannotVerify() {
        String code=codes.reserve(address,now);
        codes.invalidateDelivery(db.queryForObject("SELECT challenge_id FROM pilot_meta.signup_codes WHERE slot=1",java.util.UUID.class));
        assertFalse(restart().consume(address,code,now));
        assertThrows(ResponseStatusException.class,()->restart().reserve(address,now));
    }
    @Test void concurrentSendReservesOneSlot() throws Exception {
        java.util.concurrent.Callable<Boolean> request = () -> {
            try {
                restart().reserve(address, now);
                return true;
            } catch (ResponseStatusException e) {
                assertEquals(429, e.getStatusCode().value());
                return false;
            }
        };
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var one = pool.submit(request);
            var two = pool.submit(request);
            assertNotEquals(one.get(), two.get());
        }
        assertEquals(1, db.queryForObject(
                "SELECT count(*) FROM pilot_meta.signup_codes WHERE sent_ms IS NOT NULL", Integer.class));
    }
    @Test void concurrentConsumption() throws Exception {
        String code=codes.reserve(address,now);
        try(var pool=java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var one=pool.submit(()->restart().consume(address,code,now));
            var two=pool.submit(()->restart().consume(address,code,now));
            assertNotEquals(one.get(),two.get());
        }
    }
}
