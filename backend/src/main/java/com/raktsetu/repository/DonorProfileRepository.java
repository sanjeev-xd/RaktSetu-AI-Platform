package com.raktsetu.repository;

import com.raktsetu.entity.DonorProfile;
import com.raktsetu.enums.DonorAvailability;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Lock;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface DonorProfileRepository extends JpaRepository<DonorProfile, UUID>, JpaSpecificationExecutor<DonorProfile> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select donor from DonorProfile donor where donor.id = :id")
    Optional<DonorProfile> findByIdForUpdate(@Param("id") UUID id);

    @Query("select donor.user.id from DonorProfile donor where donor.id = :id")
    Optional<UUID> findAccountId(@Param("id") UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select donor from DonorProfile donor where donor.user.id = :userId")
    Optional<DonorProfile> findByUser_IdForUpdate(@Param("userId") UUID userId);

    @EntityGraph(attributePaths = "user")
    Page<DonorProfile> findAll(Specification<DonorProfile> specification, Pageable pageable);
    Optional<DonorProfile> findByUser_Id(UUID userId);
    Optional<DonorProfile> findByUser_Email(String email);
    boolean existsByUser_Id(UUID userId);
    java.util.List<DonorProfile> findAllByAvailability(DonorAvailability availability);
    long countByAvailability(DonorAvailability availability);
    long countByBloodGroup(com.raktsetu.enums.BloodGroup bloodGroup);
    long countByCreatedAtBetween(java.time.Instant from, java.time.Instant to);
}
