package com.raktsetu.service;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.raktsetu.entity.DonorContactRequest;
import com.raktsetu.entity.DonorProfile;
import com.raktsetu.enums.DonorContactStatus;
import com.raktsetu.enums.BloodRequestStatus;
import com.raktsetu.enums.NotificationType;
import com.raktsetu.enums.VerificationStatus;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@Service
public class DonorRewardsService {
    public static final String ASSISTANCE_TERMS = "This benefit provides conditional blood assistance subject to availability, medical compatibility, clinical urgency, hospital authorization and applicable policy. It does not guarantee blood availability, free blood or priority over medically urgent patients.";
    private static final String SELECT_EVENTS = """
            SELECT e.*, r.request_code FROM donor_reward_events e
            JOIN donor_contact_requests c ON c.id = e.contact_id
            JOIN blood_requests r ON r.id = c.blood_request_id
            """;

    private final DonorRewardPolicy policy;
    private final JdbcTemplate jdbc;
    private final NotificationService notifications;
    private final DonorProfileService profiles;

    public DonorRewardsService(DonorRewardPolicy policy, JdbcTemplate jdbc,
                               NotificationService notifications, DonorProfileService profiles) {
        this.policy = policy;
        this.jdbc = jdbc;
        this.notifications = notifications;
        this.profiles = profiles;
    }

    /** Called by the authorized completion workflow while it holds the donor row lock. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void issueForCompletion(DonorContactRequest contact, DonorProfile donor, LocalDate donationDate,
                                   LocalDate priorDonation) {
        if (contact.getStatus() != DonorContactStatus.COMPLETED || contact.getCompletedAt() == null
                || !contact.getDonorProfile().getId().equals(donor.getId())) {
            throw new IllegalArgumentException("Rewards require an authoritative completed donor contact");
        }
        if (donor.getVerificationStatus() != VerificationStatus.APPROVED
                || contact.getBloodRequest().getStatus() == BloodRequestStatus.CANCELLED) return;
        if (priorDonation != null && donationDate.isBefore(priorDonation.plusDays(profiles.minimumDonationIntervalDays()))) {
            return;
        }
        if (policy.certificates()) issue(contact, donor, donationDate, "CERTIFICATE", "donation", 0, null);
        if (policy.points() > 0) issue(contact, donor, donationDate, "POINTS", "donation", policy.points(), null);
        if (policy.milestone() > 0 && completedCount(donor.getId()) >= policy.milestone()) {
            issue(contact, donor, donationDate, "BADGE", "donations-" + policy.milestone(), 0, null);
        }
        if (policy.assistance() && !Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM donor_reward_events
                    WHERE donor_profile_id = ? AND kind = 'BENEFIT' AND expires_at > ?)
                """, Boolean.class, donor.getId(), contact.getCompletedAt().atOffset(ZoneOffset.UTC)))) {
            issue(contact, donor, donationDate, "BENEFIT", "six-month", 0, expiresAfterSixMonths(contact.getCompletedAt()));
        }
    }

    static Instant expiresAfterSixMonths(Instant completion) {
        return completion.atOffset(ZoneOffset.UTC).plusMonths(6).toInstant();
    }

    private void issue(DonorContactRequest contact, DonorProfile donor, LocalDate date, String kind,
                       String key, int points, Instant expires) {
        boolean exists = Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM donor_reward_events WHERE kind = ? AND reward_key = ?
                   AND (contact_id = ? OR (kind = 'BADGE' AND donor_profile_id = ?)))
                """, Boolean.class, kind, key, contact.getId(), donor.getId()));
        if (exists) return;
        UUID eventId = UUID.randomUUID();
        var hospital = contact.getBloodRequest().getHospitalProfile();
        jdbc.update("""
                INSERT INTO donor_reward_events
                    (id, donor_profile_id, contact_id, actor_user_id, kind, reward_key, points,
                     donation_date, issued_at, expires_at, certificate_name, certificate_issuer)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, eventId, donor.getId(), contact.getId(), hospital.getUser().getId(), kind, key, points,
                date, contact.getCompletedAt().atOffset(ZoneOffset.UTC),
                expires == null ? null : expires.atOffset(ZoneOffset.UTC),
                kind.equals("CERTIFICATE") ? limitDisplay(donor.getUser().getName()) : null,
                kind.equals("CERTIFICATE") ? limitDisplay(hospital.getHospitalName()) : null);
        String title = switch (kind) {
            case "CERTIFICATE" -> "Donation certificate issued";
            case "POINTS" -> "Recognition points awarded";
            case "BADGE" -> "Donation milestone reached";
            default -> "Conditional blood assistance recorded";
        };
        notifications.publish(donor.getUser(), title, "View the details in Rewards & Benefits.",
                NotificationType.DONOR_REWARD, null, "donor-reward:" + eventId);
    }

    private String limitDisplay(String name) {
        return name.codePoints().limit(200).collect(StringBuilder::new, StringBuilder::appendCodePoint,
                StringBuilder::append).toString();
    }

    @Transactional(readOnly = true)
    public Summary summary(String email) {
        DonorProfile donor = profiles.requireOwnProfile(email);
        UUID id = donor.getId();
        long points = jdbc.queryForObject("SELECT COALESCE(SUM(points), 0) FROM donor_reward_events WHERE donor_profile_id = ?",
                Long.class, id);
        LocalDate last = donor.getLastDonationDate();
        return new Summary(points, completedCount(id),
                last == null ? null : last.plusDays(profiles.minimumDonationIntervalDays()),
                policy, ASSISTANCE_TERMS);
    }

    private long completedCount(UUID donor) {
        return jdbc.queryForObject("""
                SELECT count(*) FROM donor_contact_requests
                WHERE donor_profile_id = ? AND status = 'COMPLETED' AND completed_at IS NOT NULL
                """, Long.class, donor);
    }

    @Transactional(readOnly = true)
    public EventPage ownEvents(String email, String kind, int page, int size) {
        UUID id = profiles.requireOwnProfile(email).getId();
        return events(" WHERE e.donor_profile_id = ?", List.of(id), kind, page, size, false);
    }

    @Transactional(readOnly = true)
    public EventPage adminEvents(UUID donor, String kind, LocalDate from, LocalDate through, int page, int size) {
        if (from != null && through != null && from.isAfter(through)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Date range is reversed");
        }
        StringBuilder where = new StringBuilder(" WHERE 1=1");
        List<Object> args = new ArrayList<>();
        if (donor != null) {
            where.append(" AND e.donor_profile_id = ?");
            args.add(donor);
        }
        if (from != null) {
            where.append(" AND e.donation_date >= ?");
            args.add(from);
        }
        if (through != null) {
            where.append(" AND e.donation_date <= ?");
            args.add(through);
        }
        return events(where.toString(), args, kind, page, size, true);
    }

    private EventPage events(String where, List<Object> baseArgs, String kind, int page, int size, boolean admin) {
        if (page < 0 || size < 1 || size > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid rewards pagination");
        }
        List<Object> args = new ArrayList<>(baseArgs);
        if (kind != null) {
            if (!List.of("CERTIFICATE", "POINTS", "BADGE", "BENEFIT").contains(kind)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown reward category");
            }
            where += " AND e.kind = ?";
            args.add(kind);
        }
        long total = jdbc.queryForObject("SELECT count(*) FROM donor_reward_events e" + where, Long.class, args.toArray());
        args.add(size);
        args.add((long) page * size);
        var rows = jdbc.query(SELECT_EVENTS + where + " ORDER BY e.issued_at DESC, e.id DESC LIMIT ? OFFSET ?",
                (rs, index) -> event(rs, admin), args.toArray());
        return new EventPage(rows, total, page, size);
    }

    @Transactional(readOnly = true)
    public RewardEvent certificate(String email, UUID id) {
        return jdbc.query(SELECT_EVENTS + " WHERE e.id = ? AND e.donor_profile_id = ? AND e.kind = 'CERTIFICATE'",
                (rs, index) -> event(rs, false), id, profiles.requireOwnProfile(email).getId())
                .stream().findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    public DonorRewardPolicy policy() { return policy; }

    @Transactional(readOnly = true)
    public Map<String, Object> adminStatistics() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("policy", policy);
        result.put("totals", jdbc.queryForMap("""
                SELECT count(*) FILTER (WHERE kind = 'CERTIFICATE') AS "certificates",
                    COALESCE(sum(points), 0) AS "recognitionPoints",
                    count(*) FILTER (WHERE kind = 'BADGE') AS "badges",
                    count(*) FILTER (WHERE kind = 'BENEFIT' AND expires_at > CURRENT_TIMESTAMP) AS "activeBenefits",
                    count(*) FILTER (WHERE kind = 'BENEFIT' AND expires_at <= CURRENT_TIMESTAMP) AS "expiredBenefits"
                FROM donor_reward_events
                """));
        return result;
    }

    private RewardEvent event(ResultSet rs, boolean admin) throws SQLException {
        OffsetDateTime expiry = rs.getObject("expires_at", OffsetDateTime.class);
        Instant expires = expiry == null ? null : expiry.toInstant();
        return new RewardEvent(rs.getObject("id", UUID.class), admin ? rs.getObject("donor_profile_id", UUID.class) : null,
                admin ? rs.getObject("actor_user_id", UUID.class) : null,
                rs.getString("kind"), rs.getString("reward_key"), rs.getInt("points"), rs.getString("request_code"),
                rs.getObject("donation_date", LocalDate.class), rs.getObject("issued_at", OffsetDateTime.class).toInstant(),
                expires, expires == null ? null : expires.isAfter(Instant.now()) ? "ACTIVE" : "EXPIRED",
                admin ? null : rs.getString("certificate_name"), admin ? null : rs.getString("certificate_issuer"));
    }

    public record Summary(long recognitionPoints, long completedDonations, LocalDate nextEligibleDate,
                          DonorRewardPolicy policy, String assistanceTerms) {}
    public record EventPage(List<RewardEvent> content, long totalElements, int page, int size) {}
    public record RewardEvent(UUID id, UUID donorProfileId, UUID actorUserId, String kind, String rewardKey, int points,
                              String donationReference, LocalDate donationDate, Instant issuedAt, Instant expiresAt,
                              String status, String donorName, String issuer) {
        @JsonProperty
        public LocalDate issuanceDate() {
            return issuedAt.atZone(DonorContactRequest.DONATION_ZONE).toLocalDate();
        }
    }
}
