package com.raktsetu.service;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Map;
import java.util.List;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

@Service
@Profile("pilot")
public class SignupCodes {
    private final JdbcTemplate db;
    private final TransactionTemplate tx;
    private final SecretKey otpKey;
    private final SecureRandom random = new SecureRandom();
    @Value("${BREVO_API_KEY:}") private String key="";
    @Value("${SIGNUP_SENDER_EMAIL:}") private String sender="";

    public SignupCodes(JdbcTemplate db, PlatformTransactionManager manager, SecretKey jwtSecretKey) {
        this.db = db;
        this.tx = new TransactionTemplate(manager);
        // Derive a dedicated key without introducing another deployment secret.
        this.otpKey = new SecretKeySpec(mac(jwtSecretKey,"raktsetu/signup/v1"), "HmacSHA256");
    }

    private static byte[] mac(SecretKey secret, String input) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(secret);
            return mac.doFinal(input.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Signup verification unavailable",e);
        }
    }

    private String tag(String input) {
        return HexFormat.of().formatHex(mac(otpKey,input));
    }

    private void lock(long now) {
        db.queryForObject("SELECT slot FROM pilot_meta.signup_codes WHERE slot=1 FOR UPDATE", Integer.class);
        db.update("""
            UPDATE pilot_meta.signup_codes SET address_tag=NULL, challenge_id=NULL, code_tag=NULL
            WHERE address_tag IS NOT NULL AND sent_ms<=?
            """, now-600_000);
    }

    String reserve(String email, Instant now) {
        return issue(email,now,UUID.randomUUID());
    }

    private String issue(String email, Instant now, UUID id) {
        long time=now.toEpochMilli();
        String address=tag("address:"+email);
        return tx.execute(status -> {
            lock(time);
            Integer slot=db.queryForObject("""
                SELECT min(slot) FROM pilot_meta.signup_codes
                WHERE sent_ms IS NULL OR sent_ms<=?
                """,Integer.class,time-86_400_000);
            if (slot==null || db.queryForObject("""
                SELECT count(*) FROM pilot_meta.signup_codes WHERE address_tag=? AND sent_ms>?
                """,Integer.class,address,time-60_000)>0)
                throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS);
            db.update("""
                UPDATE pilot_meta.signup_codes SET address_tag=NULL, challenge_id=NULL, code_tag=NULL
                WHERE address_tag=?
                """,address);
            String code=Integer.toString(10000000 + random.nextInt(90000000));
            db.update("""
                UPDATE pilot_meta.signup_codes SET sent_ms=?, address_tag=?, challenge_id=?, code_tag=?, attempts=0
                WHERE slot=?
                """,time,address,id,tag("code:"+address+":"+id+":"+code),slot);
            return code;
        });
    }

    boolean consume(String email, String code, Instant now) {
        String address=tag("address:"+email);
        return Boolean.TRUE.equals(tx.execute(status -> {
            lock(now.toEpochMilli());
            var rows=db.queryForList("""
                SELECT slot, challenge_id, code_tag, attempts FROM pilot_meta.signup_codes
                WHERE address_tag=? AND attempts<5 AND code_tag IS NOT NULL FOR UPDATE
                """, address);
            if (rows.size()!=1) return false;
            var row=rows.get(0);
            String expected=tag("code:"+address+":"+row.get("challenge_id")+":"+code);
            boolean ok=MessageDigest.isEqual(HexFormat.of().parseHex(expected),
                    HexFormat.of().parseHex((String)row.get("code_tag")));
            int attempts=((Number)row.get("attempts")).intValue()+1;
            if (ok || attempts==5) {
                db.update("UPDATE pilot_meta.signup_codes SET code_tag=NULL, attempts=? WHERE slot=?",
                        attempts,row.get("slot"));
            } else {
                db.update("UPDATE pilot_meta.signup_codes SET attempts=? WHERE slot=?",attempts,row.get("slot"));
            }
            return ok;
        }));
    }

    void invalidateDelivery(UUID id) {
        db.update("UPDATE pilot_meta.signup_codes SET code_tag=NULL, attempts=5 WHERE challenge_id=?",id);
    }

    public void send(String email) {
        if (key.isBlank() || sender.isBlank()) throw unavailable();
        UUID id=UUID.randomUUID();
        String code = issue(email, Instant.now(),id);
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
            invalidateDelivery(id);
            throw unavailable();
        }
    }

    private ResponseStatusException unavailable() {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Email verification unavailable");
    }
}
