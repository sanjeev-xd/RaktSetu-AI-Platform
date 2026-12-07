package com.raktsetu.service;

import com.raktsetu.enums.UserRole;
import com.raktsetu.repository.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
public class BloodBankDonationIntakeService {
    private final JdbcTemplate jdbc;
    private final UserRepository users;
    private final AccountSessionService sessions;
    private final BloodBankRequestAssignmentService assignments;

    public BloodBankDonationIntakeService(JdbcTemplate jdbc, UserRepository users,
                                           AccountSessionService sessions,
                                           BloodBankRequestAssignmentService assignments) {
        this.jdbc = jdbc;
        this.users = users;
        this.sessions = sessions;
        this.assignments = assignments;
    }

    boolean available() {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists (select 1 from information_schema.tables
                    where lower(table_schema) = 'public' and lower(table_name) = 'blood_bank_donation_intake')
                """, Boolean.class));
    }

    List<DailyIntake> daily(UUID bankId, LocalDate from, LocalDate through) {
        return jdbc.query("""
                select collected_on, sum(units) as units from public.blood_bank_donation_intake
                where blood_bank_profile_id = ? and collected_on between ? and ?
                group by collected_on order by collected_on
                """, (row, index) -> new DailyIntake(row.getObject("collected_on", LocalDate.class),
                row.getLong("units")), bankId, from, through);
    }

    @Transactional
    public void record(String email, UUID intakeId, LocalDate date, int units) {
        users.findByEmailForUpdate(email.trim().toLowerCase(Locale.ROOT))
                .filter(user -> user.getRole() == UserRole.BLOOD_BANK && sessions.operational(user))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN));
        UUID bankId = assignments.requireVerifiedBankOwner(email).getId();
        if (!available()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Donation intake storage is unavailable");
        if (date.isAfter(LocalDate.now())) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Collection date cannot be in the future");
        int inserted = jdbc.update("""
                insert into public.blood_bank_donation_intake (intake_id, blood_bank_profile_id, collected_on, units)
                values (?, ?, ?, ?) on conflict (intake_id) do nothing
                """, intakeId, bankId, date, units);
        if (inserted == 0 && !Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists (select 1 from public.blood_bank_donation_intake
                    where intake_id = ? and blood_bank_profile_id = ? and collected_on = ? and units = ?)
                """, Boolean.class, intakeId, bankId, date, units))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Intake ID already used");
        }
    }

    record DailyIntake(LocalDate date, long units) {}
}
