package com.raktsetu.dto.admin;
import com.raktsetu.enums.*;
import java.time.Instant;
import java.util.UUID;
public record AdminRequestRecord(UUID id, String requestCode, UUID hospitalProfileId, String hospitalName,
    String city, BloodGroup group, BloodRequestComponent component, int units, BloodRequestUrgency urgency,
    BloodRequestStatus status, Instant createdAt, long matchedContacts, long acceptedContacts,
    long completedDonations) {}
