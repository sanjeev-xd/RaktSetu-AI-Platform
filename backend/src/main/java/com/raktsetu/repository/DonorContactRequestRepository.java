package com.raktsetu.repository;

import com.raktsetu.entity.DonorContactRequest;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface DonorContactRequestRepository extends JpaRepository<DonorContactRequest, UUID> {
    @org.springframework.data.jpa.repository.EntityGraph(attributePaths={"bloodRequest","donorProfile"})
    org.springframework.data.domain.Page<DonorContactRequest> findAllByStatus(com.raktsetu.enums.DonorContactStatus status,org.springframework.data.domain.Pageable pageable);
    long countByStatus(com.raktsetu.enums.DonorContactStatus status);
    @org.springframework.data.jpa.repository.Query("select count(distinct c.bloodRequest.id) from DonorContactRequest c where c.status = com.raktsetu.enums.DonorContactStatus.COMPLETED")
    long countRequestsWithCompletedDonation();
    long countByStatusAndCompletedAtBetween(com.raktsetu.enums.DonorContactStatus status, java.time.Instant from, java.time.Instant to);
    @org.springframework.data.jpa.repository.Query("select c.bloodRequest.id, c.status, count(c) from DonorContactRequest c where c.bloodRequest.id in :requestIds group by c.bloodRequest.id, c.status")
    java.util.List<Object[]> countContactStatusesByRequestIds(@org.springframework.data.repository.query.Param("requestIds") java.util.Collection<UUID> requestIds);
    boolean existsByBloodRequest_IdAndDonorProfile_Id(UUID requestId, UUID donorProfileId);
    @org.springframework.data.jpa.repository.EntityGraph(attributePaths="donorProfile")
    List<DonorContactRequest> findAllByBloodRequest_IdOrderByCreatedAtDesc(UUID requestId);
    List<DonorContactRequest> findAllByDonorProfile_User_EmailOrderByCreatedAtDesc(String email);
    Optional<DonorContactRequest> findByIdAndDonorProfile_User_Email(UUID id, String email);
    Optional<DonorContactRequest> findByIdAndBloodRequest_RequestCodeAndBloodRequest_HospitalProfile_User_Email(
            UUID id, String requestCode, String email);
}
