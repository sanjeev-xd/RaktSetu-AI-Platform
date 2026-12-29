package com.raktsetu.service;

import com.raktsetu.enums.NotificationType;
import com.raktsetu.repository.DonorProfileRepository;
import com.raktsetu.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(name = "app.rewards.reminders-enabled", havingValue = "true")
public class DonorRewardReminders {
    @org.springframework.beans.factory.annotation.Value("${app.synthetic-demo:false}")
    private boolean syntheticDemo;
    @org.springframework.beans.factory.annotation.Value("#{environment.matchesProfiles('pilot')}")
    private boolean pilot;
    private static final Logger LOGGER = LoggerFactory.getLogger(DonorRewardReminders.class);
    private final DonorRewardPolicy policy;
    private final JdbcTemplate jdbc;
    private final DonorProfileRepository donors;
    private final DonorProfileService profiles;
    private final NotificationService notifications;
    private final TransactionTemplate transactions;
    private final UserRepository users;
    private final AccountSessionService sessions;

    public DonorRewardReminders(DonorRewardPolicy policy, JdbcTemplate jdbc, DonorProfileRepository donors,
                               DonorProfileService profiles, NotificationService notifications,
                               TransactionTemplate transactions, UserRepository users, AccountSessionService sessions) {
        this.policy = policy;
        this.jdbc = jdbc;
        this.donors = donors;
        this.profiles = profiles;
        this.notifications = notifications;
        this.transactions = transactions;
        this.users = users;
        this.sessions = sessions;
    }

    @org.springframework.context.event.EventListener(org.springframework.boot.context.event.ApplicationReadyEvent.class)
    public void catchUp() {
        if (syntheticDemo || pilot) publishDue();
    }

    @Scheduled(cron = "${app.rewards.reminder-cron:0 15 * * * *}", zone = "UTC")
    public void publishDue() {
        if (policy.reminderDays() < 0) return;
        LocalDate today = LocalDate.now();
        int interval = profiles.minimumDonationIntervalDays();
        LocalDate earliest = syntheticDemo || pilot ? today.minusDays(7) : today;
        LocalDate lastFrom = earliest.minusDays(interval);
        LocalDate lastThrough = today.plusDays(policy.reminderDays()).minusDays(interval);
        LocalDate utcToday = LocalDate.now(ZoneOffset.UTC);
        var start = utcToday.atStartOfDay().atOffset(ZoneOffset.UTC);
        var end = utcToday.plusDays((long) policy.reminderDays() + 1).atStartOfDay().atOffset(ZoneOffset.UTC);
        var candidates = jdbc.query("""
                SELECT donor_profile_id FROM donor_profile_donation_dates
                GROUP BY donor_profile_id HAVING max(donation_date) BETWEEN ? AND ?
                UNION SELECT donor_profile_id FROM donor_reward_events
                WHERE kind = 'BENEFIT' AND expires_at >= ? AND expires_at < ?
                """, (row, index) -> row.getObject(1, UUID.class), lastFrom, lastThrough, start, end);
        for (UUID id : candidates) {
            try {
                transactions.executeWithoutResult(status -> {
                    var account = donors.findAccountId(id).flatMap(users::findByIdForNotificationUpdate);
                    if (account.isEmpty() || !sessions.operational(account.get())) return;
                    donors.findByIdForUpdate(id).ifPresent(donor -> {
                    LocalDate lastDonation = donor.getLastDonationDate();
                    if (lastDonation != null) {
                        LocalDate eligible = lastDonation.plusDays(interval);
                        if (!eligible.isBefore(earliest) && !eligible.isAfter(today.plusDays(policy.reminderDays()))) {
                            boolean due = !eligible.isAfter(today);
                            notifications.publish(donor.getUser(), due ? "Donation cooldown has ended" : "Donation cooldown ending soon",
                                    "Cooldown ends on " + eligible + ". Medical fitness requires a separate clinical assessment.",
                                    NotificationType.DONOR_ELIGIBILITY_REMINDER, null,
                                    "donor-eligibility-reminder:" + id + ":" + lastDonation + ":" + (due ? "due" : "lead"));
                        }
                    }
                    var expiring = jdbc.query("""
                            SELECT id FROM donor_reward_events WHERE donor_profile_id = ?
                            AND kind = 'BENEFIT' AND expires_at > CURRENT_TIMESTAMP AND expires_at < ?
                            """, (row, index) -> row.getObject(1, UUID.class), id, end);
                    for (UUID event : expiring) {
                        notifications.publish(donor.getUser(), "Conditional assistance expiring soon",
                                "Review the validity and conditions in Rewards & Benefits.",
                                NotificationType.DONOR_BENEFIT_EXPIRY_REMINDER, null, "donor-benefit-expiry:" + event);
                    }
                    });
                });
            } catch (RuntimeException error) {
                LOGGER.warn("Could not publish a donor reward reminder ({})", error.getClass().getSimpleName());
            }
        }
    }
}
