package com.raktsetu.repository;

import com.raktsetu.entity.BloodBankProfile;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import com.raktsetu.enums.VerificationStatus;

public interface BloodBankProfileRepository extends JpaRepository<BloodBankProfile, UUID>, org.springframework.data.jpa.repository.JpaSpecificationExecutor<BloodBankProfile> {
    @org.springframework.data.jpa.repository.EntityGraph(attributePaths="user")
    org.springframework.data.domain.Page<BloodBankProfile> findAll(org.springframework.data.jpa.domain.Specification<BloodBankProfile> spec,org.springframework.data.domain.Pageable pageable);
    Optional<BloodBankProfile> findByUser_Id(UUID userId);
    Optional<BloodBankProfile> findByUser_Email(String email);
    boolean existsByUser_Id(UUID userId);
    boolean existsByIdAndVerifiedTrue(UUID profileId);
    Optional<BloodBankProfile> findByRegistrationNumberIgnoreCase(String registrationNumber);
    Page<BloodBankProfile> findAllByVerificationStatus(VerificationStatus status, Pageable pageable);
    long countByVerificationStatus(VerificationStatus status);
    long countByCreatedAtBetween(java.time.Instant from, java.time.Instant to);
    @org.springframework.data.jpa.repository.Query("select p.user.id from BloodBankProfile p where p.id = :profileId")
    java.util.Optional<java.util.UUID> findAccountId(
            @org.springframework.data.repository.query.Param("profileId") java.util.UUID profileId);

}
