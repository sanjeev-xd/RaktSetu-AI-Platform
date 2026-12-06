package com.raktsetu.dto.admin;
import com.raktsetu.enums.DonorContactStatus;
import java.time.Instant;
import java.util.UUID;
public record AdminDonorContactRecord(UUID id,String requestCode,DonorContactStatus status,
    String donorReference,Instant createdAt,Instant respondedAt,Instant completedAt) {}
