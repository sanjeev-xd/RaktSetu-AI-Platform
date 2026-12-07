package com.raktsetu.repository;

import com.raktsetu.entity.HospitalProfile;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import com.raktsetu.enums.VerificationStatus;

public interface HospitalProfileRepository extends JpaRepository<HospitalProfile, UUID>, org.springframework.data.jpa.repository.JpaSpecificationExecutor<HospitalProfile> {
    @org.springframework.data.jpa.repository.EntityGraph(attributePaths="user")
    org.springframework.data.domain.Page<HospitalProfile> findAll(org.springframework.data.jpa.domain.Specification<HospitalProfile> spec,org.springframework.data.domain.Pageable pageable);
    Optional<HospitalProfile> findByUser_Id(UUID userId);
    Optional<HospitalProfile> findByUser_Email(String email);
    Optional<HospitalProfile> findByUser_EmailAndVerifiedTrue(String email);
    boolean existsByUser_Id(UUID userId);
    Optional<HospitalProfile> findByRegistrationNumberIgnoreCase(String registrationNumber);
    Page<HospitalProfile> findAllByVerificationStatus(VerificationStatus status, Pageable pageable);
    long countByVerificationStatus(VerificationStatus status);
    long countByCreatedAtBetween(java.time.Instant from, java.time.Instant to);
    @org.springframework.data.jpa.repository.Query("select p.user.id from HospitalProfile p where p.id = :profileId")
    java.util.Optional<java.util.UUID> findAccountId(
            @org.springframework.data.repository.query.Param("profileId") java.util.UUID profileId);

}
