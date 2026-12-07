package com.raktsetu.service;

import com.raktsetu.entity.BloodBankInventory;
import com.raktsetu.enums.BloodGroup;
import com.raktsetu.enums.BloodRequestComponent;
import com.raktsetu.repository.BloodBankInventoryRepository;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class BloodBankAnalyticsService {
    private static final int HISTORY_DAYS = 30;
    private static final int UPCOMING_EXPIRY_DAYS = 7;

    private final BloodBankInventoryRepository inventory;
    private final BloodBankRequestAssignmentService assignments;
    private final EntityManager entityManager;
    private final BloodBankDonationIntakeService donations;

    public BloodBankAnalyticsService(BloodBankInventoryRepository inventory,
                                     BloodBankRequestAssignmentService assignments, EntityManager entityManager,
                                     BloodBankDonationIntakeService donations) {
        this.inventory = inventory;
        this.assignments = assignments;
        this.entityManager = entityManager;
        this.donations = donations;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Report report(String email) {
        var bankId = assignments.requireVerifiedBankOwner(email).getId();
        ZoneId zone = ZoneId.systemDefault();
        LocalDate today = LocalDate.now(zone);
        LocalDate firstDay = today.minusDays(HISTORY_DAYS - 1);
        LocalDate expiryThrough = today.plusDays(UPCOMING_EXPIRY_DAYS);
        Instant from = firstDay.atStartOfDay(zone).toInstant();
        Instant until = today.plusDays(1).atStartOfDay(zone).toInstant();

        Map<StockKey, Long> stock = new LinkedHashMap<>();
        long expiredUnits = 0;
        long expiringUnits = 0;
        List<BloodBankInventory> batches = inventory.findAllByBloodBankProfile_IdOrderByExpiryDateAscCreatedAtAsc(bankId);
        for (BloodBankInventory batch : batches) {
            long units = batch.getAvailableUnits();
            if (batch.getExpiryDate().isBefore(today)) {
                expiredUnits += units;
            } else if (units > 0) {
                stock.merge(new StockKey(batch.getBloodGroup(), batch.getComponent()), units, Long::sum);
                if (!batch.getExpiryDate().isAfter(expiryThrough)) expiringUnits += units;
            }
        }

        Map<LocalDate, long[]> days = new LinkedHashMap<>();
        firstDay.datesUntil(today.plusDays(1)).forEach(day -> days.put(day, new long[4]));
        var incoming = entityManager.createQuery("""
                select new com.raktsetu.service.BloodBankAnalyticsService$Activity(a.createdAt, a.bloodRequest.units)
                from BloodBankRequestAssignment a
                where a.bloodBankProfile.id = :bankId and a.createdAt >= :from and a.createdAt < :until
                """, Activity.class).setParameter("bankId", bankId)
                .setParameter("from", from).setParameter("until", until).getResultList();
        for (Activity request : incoming) {
            long[] day = days.get(request.timestamp().atZone(zone).toLocalDate());
            day[0]++;
            day[1] += request.units();
        }

        var releases = entityManager.createQuery("""
                select new com.raktsetu.service.BloodBankAnalyticsService$Activity(r.releasedAt, r.releasedUnits)
                from BloodRequestRelease r
                where r.assignment.bloodBankProfile.id = :bankId and r.releasedAt >= :from and r.releasedAt < :until
                """, Activity.class).setParameter("bankId", bankId)
                .setParameter("from", from).setParameter("until", until).getResultList();
        for (Activity release : releases) {
            days.get(release.timestamp().atZone(zone).toLocalDate())[2] += release.units();
        }

        boolean donationStorageAvailable = donations.available();
        var intake = donationStorageAvailable ? donations.daily(bankId, firstDay, today)
                : List.<BloodBankDonationIntakeService.DailyIntake>of();
        for (var row : intake) days.get(row.date())[3] = row.units();
        List<DailyActivity> history = new ArrayList<>();
        days.forEach((date, day) -> history.add(new DailyActivity(date, day[0], day[1], day[2],
                donationStorageAvailable ? day[3] : null)));
        List<Stock> breakdown = stock.entrySet().stream()
                .map(entry -> new Stock(entry.getKey().bloodGroup(), entry.getKey().component(), entry.getValue()))
                .toList();
        return new Report(today, firstDay, expiryThrough, batches.size(),
                stock.values().stream().mapToLong(Long::longValue).sum(), expiringUnits, expiredUnits,
                incoming.size(), releases.stream().mapToLong(Activity::units).sum(), breakdown, history,
                donationStorageAvailable ? intake.stream().mapToLong(BloodBankDonationIntakeService.DailyIntake::units).sum() : null,
                "NO_VALIDATED_MODEL");
    }

    private record StockKey(BloodGroup bloodGroup, BloodRequestComponent component) {}
    public record Activity(Instant timestamp, int units) {}
    public record Stock(BloodGroup bloodGroup, BloodRequestComponent component, long units) {}
    public record DailyActivity(LocalDate date, long assignments, long requestedUnits, long releasedUnits,
                                Long collectedUnits) {}
    public record Report(LocalDate asOf, LocalDate historyFrom, LocalDate expiryThrough,
                         int inventoryBatches, long availableUnits, long expiringUnits, long expiredUnits,
                         int assignments, long releasedUnits, List<Stock> stock, List<DailyActivity> daily,
                         Long collectedUnits, String forecastStatus) {}
}
