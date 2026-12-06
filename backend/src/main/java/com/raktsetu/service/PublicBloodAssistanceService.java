package com.raktsetu.service;

import com.raktsetu.dto.BloodRequest;
import com.raktsetu.dto.request.BloodRequestResponse;
import com.raktsetu.entity.HospitalProfile;
import com.raktsetu.enums.BloodGroup;
import com.raktsetu.enums.BloodRequestComponent;
import com.raktsetu.enums.BloodRequestUrgency;
import com.raktsetu.enums.UserRole;
import com.raktsetu.enums.VerificationStatus;
import com.raktsetu.repository.HospitalProfileRepository;
import com.raktsetu.repository.UserRepository;
import com.raktsetu.security.AssistanceCredentials;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class PublicBloodAssistanceService {
    public enum State { PENDING_VERIFICATION, APPROVED, REJECTED }

    private static final String ELIGIBLE = """
            FROM public_blood_assistance_participation p
            JOIN hospital_profiles h ON h.id = p.hospital_id
            JOIN users u ON u.id = h.user_id
            WHERE p.participating AND h.verified AND h.verification_status = 'APPROVED'
              AND u.role = 'HOSPITAL' AND u.enabled AND NOT EXISTS (
                SELECT 1 FROM account_deletion_requests d
                WHERE d.user_id = u.id AND d.state = 'RECOVERY_PERIOD')
            """;
    private static final String SUMMARY = """
            id, city, blood_group, component, units, reported_urgency, state, revision,
            submitted_at, decided_at
            """;
    private final JdbcTemplate jdbc;
    private final UserRepository users;
    private final HospitalProfileRepository hospitals;
    private final AccountSessionService accounts;
    private final BloodRequestService requests;
    private final AssistanceCredentials credentials;
    private final Clock clock;
    private final boolean enabled;
    private final Duration trackingValidity;

    public PublicBloodAssistanceService(JdbcTemplate jdbc, UserRepository users, HospitalProfileRepository hospitals,
            AccountSessionService accounts, BloodRequestService requests, AssistanceCredentials credentials, Clock clock,
            @Value("${app.assistance.enabled:false}") boolean enabled,
            @Value("${app.assistance.tracking-days:30}") int trackingDays) {
        if (trackingDays < 1 || trackingDays > 365) throw new IllegalArgumentException("Invalid assistance tracking lifetime");
        this.jdbc = jdbc;
        this.users = users;
        this.hospitals = hospitals;
        this.accounts = accounts;
        this.requests = requests;
        this.credentials = credentials;
        this.clock = clock;
        this.enabled = enabled;
        trackingValidity = Duration.ofDays(trackingDays);
    }

    private void requireOpen() {
        if (!enabled) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Blood assistance is unavailable");
        credentials.requireConfigured();
    }

    @Transactional(readOnly = true)
    public List<HospitalChoice> directory(String query, int page, int size) {
        requireOpen();
        String filter = like(query);
        return jdbc.query("""
                SELECT h.id, h.hospital_name, h.city
                """ + ELIGIBLE + """
                AND (lower(h.hospital_name) LIKE lower(?) ESCAPE '!' OR lower(h.city) LIKE lower(?) ESCAPE '!')
                ORDER BY lower(h.hospital_name), h.id LIMIT ? OFFSET ?
                """, (rs, row) -> new HospitalChoice(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3)),
                filter, filter, size, page * size);
    }

    @Transactional
    public Submission submit(Submit form, String idempotencyKey) {
        requireOpen();
        if (!AssistanceCredentials.isCredential(idempotencyKey)) throw bad("Invalid submission key");
        String name = form.representativeName().strip();
        String phone = form.callbackNumber().strip();
        if (name.isBlank()) throw bad("Invalid assistance submission");
        var canonical = String.join("\n", form.hospitalId().toString(), name, phone, form.bloodGroup().name(),
                form.component().name(), Integer.toString(form.units()), form.reportedUrgency().name());
        String keyDigest = AssistanceCredentials.digest(idempotencyKey);
        Retry saved = retry(keyDigest);
        if (saved != null) return replay(saved, idempotencyKey, canonical);

        UUID owner = hospitals.findAccountId(form.hospitalId()).orElseThrow(PublicBloodAssistanceService::unavailableHospital);
        users.findByIdForNotificationUpdate(owner).orElseThrow(PublicBloodAssistanceService::unavailableHospital);
        saved = retry(keyDigest);
        if (saved != null) return replay(saved, idempotencyKey, canonical);
        String city = jdbc.query( "SELECT h.city " + ELIGIBLE + " AND h.id = ?",
                (rs, row) -> rs.getString(1), form.hospitalId()).stream().findFirst()
                .orElseThrow(PublicBloodAssistanceService::unavailableHospital);
        UUID id = UUID.randomUUID();
        int version = credentials.version();
        String token = credentials.trackingToken(idempotencyKey, version);
        String fingerprint = credentials.fingerprint(idempotencyKey, canonical, version);
        Instant now = now();
        Instant expires = now.plus(trackingValidity);
        String contact = credentials.encrypt(name + "\n" + phone, scope(id, form.hospitalId()));
        int inserted = jdbc.update("""
                INSERT INTO public_blood_assistance_requests
                  (id, hospital_id, city, blood_group, component, units, reported_urgency, encrypted_contact,
                   submission_digest, payload_fingerprint, tracking_digest, tracking_key_version,
                   tracking_expires_at, submitted_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT DO NOTHING
                """, id, form.hospitalId(), city, form.bloodGroup().name(), form.component().name(), form.units(),
                form.reportedUrgency().name(), contact, keyDigest, fingerprint, AssistanceCredentials.digest(token),
                version, timestamp(expires), timestamp(now));
        if (inserted == 0) {
            saved = retry(keyDigest);
            if (saved == null) throw conflict("Submission could not be recorded. Please retry.");
            return replay(saved, idempotencyKey, canonical);
        }
        event(id, 1, State.PENDING_VERIFICATION, null, now);
        return new Submission(token, expires, false);
    }

    @Transactional(readOnly = true)
    public Tracking track(String token) {
        requireOpen();
        if (!AssistanceCredentials.isCredential(token)) throw notFound();
        return jdbc.query("""
                SELECT state FROM public_blood_assistance_requests
                WHERE tracking_digest = ? AND tracking_expires_at > ?
                """, (rs, row) -> new Tracking(State.valueOf(rs.getString(1))),
                AssistanceCredentials.digest(token), timestamp(now())).stream().findFirst().orElseThrow(
                PublicBloodAssistanceService::notFound);
    }

    @Transactional(readOnly = true)
    public Participation participation(Actor actor) {
        requireOpen();
        return new Participation(participates(hospital(actor, false).getId()));
    }

    @Transactional
    public Participation participation(Actor actor, boolean participating) {
        requireOpen();
        UUID hospital = hospital(actor, true).getId();
        jdbc.update("""
                INSERT INTO public_blood_assistance_participation (hospital_id, participating)
                VALUES (?, ?) ON CONFLICT DO NOTHING
                """, hospital, participating);
        jdbc.update("UPDATE public_blood_assistance_participation SET participating = ? WHERE hospital_id = ?",
                participating, hospital);
        return new Participation(participating);
    }

    @Transactional(readOnly = true)
    public QueuePage queue(Actor actor, State state, BloodRequestUrgency urgency, String reference,
                           Instant from, Instant until, int page, int size) {
        requireOpen();
        UUID hospital = hospital(actor, false).getId();
        StringBuilder where = new StringBuilder(" WHERE hospital_id = ? ");
        var args = new ArrayList<Object>();
        args.add(hospital);
        if (state != null) { where.append(" AND state = ? "); args.add(state.name()); }
        if (urgency != null) { where.append(" AND reported_urgency = ? "); args.add(urgency.name()); }
        if (reference != null && !reference.isBlank()) {
            where.append(" AND lower(CAST(id AS varchar)) LIKE lower(?) ESCAPE '!' ");
            args.add(like(reference));
        }
        if (from != null) { where.append(" AND submitted_at >= ? "); args.add(timestamp(from)); }
        if (until != null) { where.append(" AND submitted_at < ? "); args.add(timestamp(until)); }
        if (from != null && until != null && !from.isBefore(until)) throw bad("Invalid date interval");
        String table = " FROM public_blood_assistance_requests" + where;
        long total = jdbc.queryForObject("SELECT count(*)" + table, Long.class, args.toArray());
        args.add(size);
        args.add(page * size);
        List<Summary> items = jdbc.query("SELECT " + SUMMARY + table + " ORDER BY submitted_at DESC, id DESC LIMIT ? OFFSET ?",
                (rs, row) -> summary(rs), args.toArray());
        return new QueuePage(items, total, page, size);
    }

    @Transactional
    public Detail details(Actor actor, UUID id) {
        requireOpen();
        UUID hospital = hospital(actor, true).getId();
        return jdbc.query("SELECT " + SUMMARY + ", encrypted_contact, rejection_reason FROM public_blood_assistance_requests "
                        + "WHERE id = ? AND hospital_id = ?", (rs, row) -> {
                    String[] contact = credentials.decrypt(rs.getString("encrypted_contact"), scope(id, hospital)).split("\n", 2);
                    return new Detail(summary(rs), contact[0], contact[1], rs.getString("rejection_reason"));
                }, id, hospital).stream().findFirst().orElseThrow(PublicBloodAssistanceService::notFound);
    }

    public BloodRequestResponse approve(Actor actor, UUID id, Approve input) {
        requireOpen();
        HospitalProfile initial = hospital(actor, false);
        UUID hospitalId = initial.getId();
        assertPending(id, hospitalId, input.expectedRevision(), false);
        var official = new BloodRequest(input.bloodGroup(), input.component(), input.units(), input.urgency(),
                initial.getHospitalName(), initial.getCity());
        return requests.create(actor.email(), official, new BloodRequestService.Approval() {
            @Override
            public void verify(HospitalProfile hospital) {
                if (!hospitalId.equals(hospital.getId()) || !actor.userId().equals(hospital.getUser().getId())
                        || hospital.getVerificationStatus() != VerificationStatus.APPROVED
                        || accounts.version(actor.userId()) != actor.version() || !participates(hospitalId)) {
                    throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Hospital participation is unavailable");
                }
                assertPending(id, hospitalId, input.expectedRevision(), true);
            }

            @Override
            public void record(UUID officialRequest) {
                decide(id, hospitalId, actor.userId(), input.expectedRevision(), State.APPROVED, officialRequest, null);
            }
        });
    }

    @Transactional
    public State reject(Actor actor, UUID id, Reject input) {
        requireOpen();
        String reason = input.reason().strip();
        if (reason.isBlank()) throw bad("A rejection reason is required");
        UUID hospital = hospital(actor, true).getId();
        assertPending(id, hospital, input.expectedRevision(), true);
        decide(id, hospital, actor.userId(), input.expectedRevision(), State.REJECTED, null, reason);
        return State.REJECTED;
    }

    private void decide(UUID id, UUID hospital, UUID actor, long revision, State state, UUID official, String reason) {
        Instant now = now();
        if (jdbc.update("""
                UPDATE public_blood_assistance_requests SET state = ?, revision = revision + 1,
                    official_request_id = ?, decided_by = ?, decided_at = ?, rejection_reason = ?
                WHERE id = ? AND hospital_id = ? AND state = 'PENDING_VERIFICATION' AND revision = ?
                """, state.name(), official, actor, timestamp(now), reason, id, hospital, revision) != 1) {
            throw conflict("Assistance request changed. Refresh and review the latest state.");
        }
        event(id, revision + 1, state, actor, now);
    }

    private void event(UUID id, long revision, State state, UUID actor, Instant now) {
        jdbc.update("""
                INSERT INTO public_blood_assistance_events (request_id, revision, state, actor_id, occurred_at)
                VALUES (?, ?, ?, ?, ?)
                """, id, revision, state.name(), actor, timestamp(now));
    }

    private void assertPending(UUID id, UUID hospital, long revision, boolean lock) {
        var current = jdbc.query("""
                SELECT state, revision FROM public_blood_assistance_requests WHERE id = ? AND hospital_id = ?
                """ + (lock ? " FOR UPDATE" : ""), (rs, row) -> new Decision(State.valueOf(rs.getString(1)), rs.getLong(2)),
                id, hospital).stream().findFirst().orElseThrow(PublicBloodAssistanceService::notFound);
        if (current.revision() != revision || current.state() != State.PENDING_VERIFICATION) {
            throw conflict("Assistance request changed. Refresh and review the latest state.");
        }
    }

    private HospitalProfile hospital(Actor actor, boolean lock) {
        var account = (lock ? users.findByIdForNotificationUpdate(actor.userId()) : users.findById(actor.userId()))
                .filter(user -> user.getRole() == UserRole.HOSPITAL && accounts.operational(user)
                        && accounts.version(user.getId()) == actor.version())
                .orElseThrow(PublicBloodAssistanceService::unavailableHospital);
        return hospitals.findByUser_Id(account.getId())
                .filter(profile -> profile.isVerified() && profile.getVerificationStatus() == VerificationStatus.APPROVED)
                .orElseThrow(PublicBloodAssistanceService::unavailableHospital);
    }

    private boolean participates(UUID hospital) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM public_blood_assistance_participation WHERE hospital_id = ? AND participating)
                """, Boolean.class, hospital));
    }

    private Retry retry(String digest) {
        return jdbc.query("""
                SELECT tracking_key_version, payload_fingerprint, tracking_expires_at
                FROM public_blood_assistance_requests WHERE submission_digest = ?
                """, (rs, row) -> new Retry(rs.getInt(1), rs.getString(2),
                rs.getObject(3, OffsetDateTime.class).toInstant()), digest).stream().findFirst().orElse(null);
    }

    private Submission replay(Retry row, String key, String canonical) {
        if (!row.expires().isAfter(now()) || !row.fingerprint().equals(credentials.fingerprint(key, canonical, row.version()))) {
            throw conflict("Submission key already used");
        }
        return new Submission(credentials.trackingToken(key, row.version()), row.expires(), true);
    }

    private Summary summary(ResultSet rs) throws SQLException {
        OffsetDateTime decided = rs.getObject("decided_at", OffsetDateTime.class);
        return new Summary(rs.getObject("id", UUID.class), rs.getString("city"), rs.getString("blood_group"),
                rs.getString("component"), rs.getInt("units"), rs.getString("reported_urgency"),
                State.valueOf(rs.getString("state")), rs.getLong("revision"),
                rs.getObject("submitted_at", OffsetDateTime.class).toInstant(),
                decided == null ? null : decided.toInstant());
    }

    private Instant now() { return clock.instant().truncatedTo(ChronoUnit.MICROS); }
    private static OffsetDateTime timestamp(Instant value) { return value.atOffset(ZoneOffset.UTC); }
    private static String scope(UUID request, UUID hospital) { return "assistance-contact:" + request + ":" + hospital; }
    private static String like(String value) {
        return "%" + (value == null ? "" : value.strip().replace("!", "!!").replace("%", "!%").replace("_", "!_")) + "%";
    }
    private static ResponseStatusException bad(String message) { return new ResponseStatusException(HttpStatus.BAD_REQUEST, message); }
    private static ResponseStatusException conflict(String message) { return new ResponseStatusException(HttpStatus.CONFLICT, message); }
    private static ResponseStatusException unavailableHospital() { return new ResponseStatusException(HttpStatus.FORBIDDEN, "Hospital assistance is unavailable"); }
    private static ResponseStatusException notFound() { return new ResponseStatusException(HttpStatus.NOT_FOUND, "Assistance request unavailable"); }

    private record Retry(int version, String fingerprint, Instant expires) {}
    private record Decision(State state, long revision) {}
    public record Actor(UUID userId, String email, long version) {}
    public record HospitalChoice(UUID id, String name, String city) {}
    public record Participation(boolean participating) {}
    public record Submission(String trackingCredential, Instant trackingExpiresAt, boolean replay) {
        @Override public String toString() { return "Assistance submission [credential omitted]"; }
    }
    public record Tracking(State state) {}
    public record Summary(UUID id, String city, String bloodGroup, String component, int units,
                          String reportedUrgency, State state, long revision, Instant submittedAt,
                          Instant decidedAt) {}
    public record Detail(Summary request, String representativeName, String callbackNumber, String rejectionReason) {
        @Override public String toString() { return "Assistance detail [contact and reason omitted]"; }
    }
    public record QueuePage(List<Summary> content, long totalElements, int page, int size) {}

    public record Submit(@NotNull UUID hospitalId,
                         @NotBlank @Size(max = 100) @Pattern(regexp = "[^\\p{Cntrl}]+") String representativeName,
                         @NotBlank @Pattern(regexp = "\\+?[0-9]{7,15}") String callbackNumber,
                         @NotNull BloodGroup bloodGroup, @NotNull BloodRequestComponent component,
                         @NotNull @Min(1) @Max(20) Integer units, @NotNull BloodRequestUrgency reportedUrgency) {
        @Override public String toString() { return "Assistance input [contact omitted]"; }
    }
    public record Approve(@NotNull @Positive Long expectedRevision, @NotNull BloodGroup bloodGroup,
                          @NotNull BloodRequestComponent component, @NotNull @Min(1) @Max(20) Integer units,
                          @NotNull BloodRequestUrgency urgency) {}
    public record Reject(@NotNull @Positive Long expectedRevision, @NotBlank @Size(max = 300)
                         @Pattern(regexp = "[^\\p{Cntrl}]+") String reason) {}
}
