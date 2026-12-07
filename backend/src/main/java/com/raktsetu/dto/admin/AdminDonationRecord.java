package com.raktsetu.dto.admin;
import com.raktsetu.enums.DonorContactStatus;
import java.time.Instant;
import java.util.UUID;
public record AdminDonationRecord(UUID id,String requestCode,String hospitalName,String city,
    String donorReference,DonorContactStatus status,Instant completedAt) {}
