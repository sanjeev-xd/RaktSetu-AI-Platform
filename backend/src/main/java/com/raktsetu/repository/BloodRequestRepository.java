package com.raktsetu.repository;

import com.raktsetu.entity.BloodRequest;
import com.raktsetu.dto.request.BloodRequestHistoryResponse;
import com.raktsetu.enums.BloodGroup;
import com.raktsetu.enums.BloodRequestComponent;
import org.springframework.data.jpa.repository.JpaRepository;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;
import java.util.List;
import java.util.UUID;

public interface BloodRequestRepository extends JpaRepository<BloodRequest, UUID>, org.springframework.data.jpa.repository.JpaSpecificationExecutor<BloodRequest> {
    @org.springframework.data.jpa.repository.EntityGraph(attributePaths="hospitalProfile")
    org.springframework.data.domain.Page<BloodRequest> findAll(org.springframework.data.jpa.domain.Specification<BloodRequest> spec,org.springframework.data.domain.Pageable pageable);
    Optional<BloodRequest> findByRequestCodeAndHospitalProfile_User_Email(String requestCode, String email);
    Optional<BloodRequest> findByRequestCode(String requestCode);
    @Query("select r.id from BloodRequest r where r.requestCode = :code and r.hospitalProfile.user.email = :email")
    Optional<UUID> findOwnedRequestId(@Param("code") String code, @Param("email") String email);

    @Query("select r.hospitalProfile.user.id from BloodRequest r where r.id = :id")
    Optional<UUID> findHospitalAccountId(@Param("id") UUID id);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from BloodRequest r where r.requestCode = :requestCode "
            + "and exists (select h.id from HospitalProfile h "
            + "where h.id = r.hospitalProfile.id and h.user.email = :email)")
    Optional<BloodRequest> findForUpdateByRequestCodeAndHospitalProfile_User_Email(
            @Param("requestCode") String requestCode, @Param("email") String email);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from BloodRequest r where r.id = :requestId")
    Optional<BloodRequest> findForUpdateById(@Param("requestId") UUID requestId);
    @Query("""
            select new com.raktsetu.dto.request.BloodRequestHistoryResponse(
                r.requestCode, r.bloodGroup, r.component, r.units, coalesce(r.directReceivedUnits, 0), r.urgency, r.status,
                r.hospitalName, r.city, r.createdAt)
            from BloodRequest r where r.hospitalProfile.id = :hospitalProfileId order by r.createdAt desc
            """)
    List<BloodRequestHistoryResponse> findHospitalHistory(@Param("hospitalProfileId") UUID hospitalProfileId);
    long countByStatus(com.raktsetu.enums.BloodRequestStatus status);
    long countByUrgency(com.raktsetu.enums.BloodRequestUrgency urgency);
    long countByBloodGroup(com.raktsetu.enums.BloodGroup bloodGroup);
    long countByCreatedAtBetween(java.time.Instant from, java.time.Instant to);

    /** Reads only fields needed for demand aggregation; no request/profile IDs or coordinates. */
    List<WeeklyDemandFact> findAllByCreatedAtGreaterThanEqualAndCreatedAtLessThan(
            Instant startInclusive, Instant endExclusive);

    interface WeeklyDemandFact {
        Instant getCreatedAt();
        BloodGroup getBloodGroup();
        BloodRequestComponent getComponent();
        Integer getUnits();
        com.raktsetu.enums.BloodRequestStatus getStatus();
        String getCity();
    }
}
