package com.raktsetu.service;

import com.raktsetu.entity.AccountDeletionRequest;
import com.raktsetu.entity.AccountDeletionRequest.State;
import com.raktsetu.entity.AccountLifecycleEvent;
import com.raktsetu.entity.User;
import com.raktsetu.enums.DonorAvailability;
import com.raktsetu.enums.NotificationType;
import com.raktsetu.enums.UserRole;
import com.raktsetu.repository.AccountDeletionRepository;
import com.raktsetu.repository.DonorProfileRepository;
import com.raktsetu.repository.UserRepository;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AccountDeletionService {
    private static final List<State> ACTIVE = List.of(State.PENDING_REVIEW, State.RECOVERY_PERIOD);
    private final AccountDeletionRepository requests;
    private final UserRepository users;
    private final DonorProfileRepository donors;
    private final AccountSessionService sessions;
    private final NotificationService notifications;
    private final PasswordEncoder passwords;
    private final EntityManager entities;
    private final JdbcTemplate jdbc;
    private final String dummyPasswordHash;
    private final Clock clock;

    public AccountDeletionService(AccountDeletionRepository requests, UserRepository users,
            DonorProfileRepository donors, AccountSessionService sessions, NotificationService notifications,
            PasswordEncoder passwords, EntityManager entities, JdbcTemplate jdbc, Clock clock) {
        this.requests = requests;
        this.users = users;
        this.donors = donors;
        this.sessions = sessions;
        this.notifications = notifications;
        this.passwords = passwords;
        this.entities = entities;
        this.jdbc = jdbc;
        this.clock = clock;
        dummyPasswordHash = passwords.encode(UUID.randomUUID().toString());
    }

    @Transactional(readOnly = true)
    public View status(UUID userId) {
        User user = users.findById(userId).orElseThrow(AccountDeletionService::unavailable);
        selfService(user);
        var current = requests.findByUserIdAndStateIn(userId, ACTIVE)
                .or(() -> requests.findFirstByUserIdOrderByRequestedAtDescIdDesc(userId));
        return view(current.orElse(null), user, now());
    }

    @Transactional
    public View submit(UUID userId, String password, boolean acknowledged) {
        User user = users.findByIdForNotificationUpdate(userId).orElseThrow(AccountDeletionService::unavailable);
        selfService(user);
        if (!acknowledged) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Acknowledgement required");
        if (!matches(password, user.getPasswordHash()))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Incorrect current password");
        if (requests.findByUserIdAndStateIn(userId, ACTIVE).isPresent()) throw conflict("DELETION_REQUEST_ALREADY_EXISTS");
        ensureEligible(user);
        Instant now = now();
        var request = requests.save(new AccountDeletionRequest(user, now));
        if (request.state() == State.RECOVERY_PERIOD) {
            donors.findByUser_IdForUpdate(userId).ifPresent(donor -> donor.setAvailability(DonorAvailability.UNAVAILABLE));
            sessions.invalidate(userId);
        } else {
            notifications.publishToAdmins("Account deletion review requested",
                    "An organization requested account deactivation.", "account-review:" + request.id());
        }
        record(request, user, user, now);
        return view(request, user, now);
    }

    @Transactional
    public View cancel(UUID userId, long expected) {
        User user = users.findByIdForNotificationUpdate(userId).orElseThrow(AccountDeletionService::unavailable);
        selfService(user);
        var request = requests.findByUserIdAndStateIn(userId, ACTIVE)
                .orElseThrow(() -> conflict("DELETION_REQUEST_NOT_PENDING"));
        verifyPending(request, expected);
        Instant now = now();
        request.cancel(now);
        record(request, user, user, now);
        return view(request, user, now);
    }

    @Transactional
    public View review(UUID actorId, UUID requestId, long expected, boolean approve, String reason) {
        UUID targetId = requests.findUserId(requestId).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Deletion request not found"));
        var locked = sessions.lockAccounts(List.of(actorId, targetId));
        User actor = locked.get(actorId);
        User target = locked.get(targetId);
        if (actor == null || !actor.isEnabled() || actor.getRole() != UserRole.ADMIN || target == null
                || target.getRole() == UserRole.ADMIN || target.getRole() == UserRole.DONOR) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Organization review unavailable");
        }
        var request = requests.findById(requestId).orElseThrow();
        verifyPending(request, expected);
        if (!approve && (reason == null || reason.isBlank() || reason.length() > 500)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A rejection reason is required");
        }
        if (approve) ensureEligible(target);
        Instant now = now();
        request.review(actorId, approve, reason == null ? null : reason.strip(), now);
        if (approve) sessions.invalidate(targetId);
        record(request, actor, target, now);
        return view(request, target, now);
    }

    @Transactional
    public Recovery recover(String email, String password, boolean complete) {
        User user = users.findByEmailForUpdate(email.strip().toLowerCase(Locale.ROOT)).orElse(null);
        boolean valid = matches(password, user == null ? dummyPasswordHash : user.getPasswordHash());
        if (!valid || user == null || !user.isEnabled() || user.getRole() == UserRole.ADMIN) throw unavailable();
        var request = requests.findByUserIdAndStateIn(user.getId(), List.of(State.RECOVERY_PERIOD))
                .orElseThrow(AccountDeletionService::unavailable);
        Instant now = now();
        if (request.effectiveState(now) == State.RETENTION_HOLD) {
            if (complete) throw conflict("ACCOUNT_RECOVERY_EXPIRED");
            return new Recovery(State.RETENTION_HOLD, request.recoveryDeadline());
        }
        if (complete) {
            request.recover(now);
            sessions.invalidate(user.getId());
            record(request, user, user, now);
        }
        return new Recovery(request.effectiveState(now), request.recoveryDeadline());
    }

    @Transactional(readOnly = true)
    public Page<View> queue(UserRole role, State state, Instant from, Instant to, int page, int size) {
        if (from != null && to != null && !from.isBefore(to))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Start date must precede end date");
        Instant now = now();
        Specification<AccountDeletionRequest> filter = (root, query, cb) -> {
            var conditions = new ArrayList<jakarta.persistence.criteria.Predicate>();
            if (role != null) conditions.add(cb.equal(root.get("role"), role));
            if (state != null) {
                State stored = state == State.RETENTION_HOLD ? State.RECOVERY_PERIOD : state;
                conditions.add(cb.equal(root.get("state"), stored));
                if (state == State.RETENTION_HOLD) conditions.add(cb.lessThanOrEqualTo(root.get("recoveryDeadline"), now));
                if (state == State.RECOVERY_PERIOD) conditions.add(cb.greaterThan(root.get("recoveryDeadline"), now));
            }
            if (from != null) conditions.add(cb.greaterThanOrEqualTo(root.get("requestedAt"), from));
            if (to != null) conditions.add(cb.lessThan(root.get("requestedAt"), to));
            return cb.and(conditions.toArray(jakarta.persistence.criteria.Predicate[]::new));
        };
        return requests.findAll(filter, PageRequest.of(Math.max(0, page), Math.min(100, Math.max(1, size)),
                Sort.by(Sort.Direction.DESC, "requestedAt", "id")))
                .map(request -> view(request, users.findById(request.userId()).orElseThrow(), now));
    }

    private void ensureEligible(User user) {
        List<String> blockers = blockers(user);
        if (!blockers.isEmpty()) {
            var problem = org.springframework.http.ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,
                    "ACCOUNT_DELETION_BLOCKED");
            problem.setProperty("blockers", blockers);
            throw new org.springframework.web.ErrorResponseException(HttpStatus.CONFLICT, problem, null);
        }
    }

    private List<String> blockers(User user) {
        UUID id = user.getId();
        var result = new ArrayList<String>();
        if (user.getRole() == UserRole.DONOR || user.getRole() == UserRole.HOSPITAL) {
            String owner = user.getRole() == UserRole.DONOR
                    ? "c.donor_profile_id IN (SELECT id FROM donor_profiles WHERE user_id = ?)"
                    : "r.hospital_profile_id IN (SELECT id FROM hospital_profiles WHERE user_id = ?)";
            String contacts = "SELECT count(*) FROM donor_contact_requests c JOIN blood_requests r ON r.id = c.blood_request_id WHERE " + owner;
            if (exists(contacts + " AND c.status = 'PENDING' AND r.status = 'CREATED'", id)) result.add("PENDING_DONOR_CONSENT");
            if (exists(contacts + " AND c.status = 'ACCEPTED' AND c.completed_at IS NULL", id))
                result.add("ACCEPTED_DONOR_COMMITMENT");
        }
        if (user.getRole() == UserRole.HOSPITAL && exists("""
                SELECT count(*) FROM blood_requests r JOIN hospital_profiles h ON h.id = r.hospital_profile_id
                WHERE h.user_id = ? AND r.status = 'CREATED'
                """, id)) result.add("ACTIVE_BLOOD_REQUEST");
        if (user.getRole() == UserRole.BLOOD_BANK || user.getRole() == UserRole.HOSPITAL) {
            String owner = user.getRole() == UserRole.BLOOD_BANK
                    ? "a.blood_bank_profile_id IN (SELECT id FROM blood_bank_profiles WHERE user_id = ?)"
                    : "r.hospital_profile_id IN (SELECT id FROM hospital_profiles WHERE user_id = ?)";
            if (exists("SELECT count(*) FROM blood_bank_request_assignments a JOIN blood_requests r ON r.id = a.blood_request_id WHERE "
                    + owner + " AND a.status IN ('PENDING','ACCEPTED')", id)) result.add("OUTSTANDING_BANK_ASSIGNMENT");
        }
        if (user.getRole() == UserRole.BLOOD_BANK && exists("""
                SELECT count(*) FROM blood_bank_inventory i JOIN blood_bank_profiles p ON p.id = i.blood_bank_profile_id
                WHERE p.user_id = ? AND i.available_units > 0 AND i.expiry_date >= ?
                """, id, LocalDate.now())) result.add("USABLE_INVENTORY");
        return List.copyOf(result);
    }

    private boolean exists(String sql, Object... args) { return jdbc.queryForObject(sql, Long.class, args) > 0; }

    private Instant now() { return clock.instant().truncatedTo(java.time.temporal.ChronoUnit.MICROS); }

    private boolean matches(String password, String hash) {
        try {
            return passwords.matches(password, hash);
        } catch (IllegalArgumentException failure) {
            return false;
        }
    }

    private View view(AccountDeletionRequest request, User user, Instant now) {
        return new View(request == null ? null : request.id(), user.getRole(),
                request == null ? null : request.effectiveState(now), request == null ? 0 : request.revision(),
                request == null ? null : request.requestedAt(), request == null ? null : request.recoveryDeadline(),
                request == null ? null : request.reviewReason(), blockers(user));
    }

    private void record(AccountDeletionRequest request, User actor, User recipient, Instant now) {
        entities.persist(new AccountLifecycleEvent(request, actor.getId(), now));
        notifications.publish(recipient, "Account lifecycle update", "Account request status: " + request.state(),
                NotificationType.ACCOUNT_LIFECYCLE_EVENT, null,
                "account-lifecycle:" + request.id() + ":" + request.revision());
    }

    private static void selfService(User user) {
        if (user.getRole() == UserRole.ADMIN || !user.isEnabled())
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "ACCOUNT_DELETION_NOT_ALLOWED");
    }

    private static void verifyPending(AccountDeletionRequest request, long expected) {
        if (request.revision() != expected) throw conflict("STALE_DELETION_REVISION");
        if (request.state() != State.PENDING_REVIEW) throw conflict("DELETION_REQUEST_NOT_PENDING");
    }

    private static ResponseStatusException unavailable() {
        return new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Account or credentials unavailable");
    }

    private static ResponseStatusException conflict(String code) {
        return new ResponseStatusException(HttpStatus.CONFLICT, code);
    }

    public record View(UUID id, UserRole role, State state, long revision, Instant requestedAt,
                       Instant recoveryDeadline, String reviewReason, List<String> blockers) {}
    public record Recovery(State state, Instant recoveryDeadline) {}
}
