package com.raktsetu.service;

import com.raktsetu.dto.auth.RegistrationRequest;
import com.raktsetu.entity.User;
import com.raktsetu.enums.UserRole;
import com.raktsetu.repository.UserRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.Duration;
import java.sql.Timestamp;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Profile("pilot")
public class PilotInvitationService {
    public static final String NOTICE = "pilot-privacy-v1";
    private final JdbcTemplate db;
    private final UserRepository users;
    private final PasswordEncoder passwords;
    private final org.springframework.transaction.support.TransactionTemplate registration;
    private final SecureRandom random = new SecureRandom();

    public PilotInvitationService(JdbcTemplate db, UserRepository users, PasswordEncoder passwords,
                                  org.springframework.transaction.PlatformTransactionManager manager) {
        this.registration = new org.springframework.transaction.support.TransactionTemplate(manager);
        this.db = db;
        this.users = users;
        this.passwords = passwords;
    }

    public record Issued(UUID id, String code, Instant expiresAt) {
        @Override public String toString() { return "Issued[" + id + "]"; }
    }

    private UUID admin(String subject) {
        return users.findByEmail(subject)
                .filter(user -> user.getRole() == UserRole.ADMIN && user.isEnabled() && user.isVerified())
                .map(User::getId).orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN));
    }

    private static ResponseStatusException invalid() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, "Account details unavailable");
    }

    public static String email(String raw) {
        String value = raw.strip().toLowerCase(Locale.ROOT);
        if (!value.matches("[^@\\s\\p{Cntrl}]+@[^@\\s\\p{Cntrl}]+[.][a-z]{2,}")
                || value.endsWith(".invalid")) throw invalid();
        return value;
    }

    // The high-entropy code also protects the low-entropy identity fields in storage.
    private static String binding(String code, String email, String phone, UserRole role) {
        if (role == null || role == UserRole.ADMIN || !phone.matches("[+][1-9][0-9]{7,14}")
                || !code.matches("[A-Za-z0-9_-]{43}")) throw invalid();
        String input = String.join("\n", "pilot-v1", code, email, phone, role.name());
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(input.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    @Transactional
    public Issued issue(String subject, String address, String phone, UserRole role,
                        boolean contactsChecked, boolean organizationApproved) {
        UUID issuer = admin(subject);
        if (!contactsChecked || (role != UserRole.DONOR && !organizationApproved)) throw invalid();
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String code = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        String digest = binding(code, email(address), phone, role);
        Instant now = Instant.now();
        Issued issued = new Issued(UUID.randomUUID(), code, now.plus(Duration.ofHours(24)));
        db.update("""
            INSERT INTO public.pilot_invitation(id,binding_digest,invited_role,issued_by,issued_at,expires_at)
            VALUES (?,?,?,?,?,?)
            """, issued.id(), digest, role.name(), issuer, Timestamp.from(now), Timestamp.from(issued.expiresAt()));
        return issued;
    }

    @Transactional
    public void revoke(String subject, UUID id) {
        UUID operator = admin(subject);
        if (db.update("""
            UPDATE public.pilot_invitation SET revoked_at=CURRENT_TIMESTAMP, revoked_by=?
            WHERE id=? AND consumed_at IS NULL AND revoked_at IS NULL
            """, operator, id) != 1) throw invalid();
    }

    @Transactional
    public void redeem(String code, RegistrationRequest request, boolean accepted, String acceptedNotice) {
        if (!NOTICE.equals(acceptedNotice)) throw invalid();
        String address = email(request.email());
        if (!accepted || request.name().strip().length() < 2 || request.password().length() < 12
                || request.password().getBytes(StandardCharsets.UTF_8).length > 72) throw invalid();
        String digest = binding(code, address, request.phone(), request.role());
        // Conditional write serializes competing redemptions. A failed insert rolls it back.
        if (db.update("""
            UPDATE public.pilot_invitation SET consumed_at=CURRENT_TIMESTAMP
            WHERE binding_digest=? AND invited_role=? AND consumed_at IS NULL AND revoked_at IS NULL
              AND expires_at>CURRENT_TIMESTAMP
              AND EXISTS (SELECT 1 FROM public.users u WHERE u.id=issued_by
                          AND u.role='ADMIN' AND u.enabled AND u.verified)
            """, digest, request.role().name()) != 1) throw invalid();
        saveAccount(request,address,digest);
    }

    // Commit attempt counts and one-time consumption even when registration fails.
    // Keep the account and its privacy receipt in a single separate transaction.
    public void direct(RegistrationRequest request, String code, SignupCodes codes) {
        String address=email(request.email());
        if (request.role()==null || request.role()==UserRole.ADMIN || request.name().strip().length()<2
                || !request.phone().matches("[+][1-9][0-9]{7,14}") || request.password().length()<12
                || request.password().getBytes(StandardCharsets.UTF_8).length>72
                || !codes.consume(address,code,Instant.now()))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid account details or expired code");
        registration.executeWithoutResult(status -> saveAccount(request,address,null));
    }

    private void saveAccount(RegistrationRequest request,String address,String digest) {
        User account = new User(request.name().strip(), address, request.phone(),
                passwords.encode(request.password()), request.role());
        // Email verification is separate from the hospital/blood bank profile approval.
        account.markVerified();
        try {
            users.saveAndFlush(account);
            if (db.update("INSERT INTO pilot_meta.privacy_receipt(user_id, notice_version) VALUES (?,?)",
                    account.getId(), NOTICE) != 1) throw invalid();
            if (digest != null && db.update("UPDATE public.pilot_invitation SET accepted_by=? WHERE binding_digest=?",
                    account.getId(), digest) != 1) throw invalid();
        } catch (DataIntegrityViolationException conflict) {
            throw invalid();
        }
    }
}
