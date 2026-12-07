package com.raktsetu.repository;

import com.raktsetu.entity.BloodBankRequestAssignment;
import com.raktsetu.enums.BloodBankRequestAssignmentStatus;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Narrow persistence API; state changes must use the column-scoped conditional update. */
public interface BloodBankRequestAssignmentRepository {
    BloodBankRequestAssignment insert(BloodBankRequestAssignment assignment);
    List<BloodBankRequestAssignment> findAllByBloodBankProfile_IdOrderByCreatedAtDesc(UUID bankProfileId);
    List<BloodBankRequestAssignment> findAllByBloodRequest_IdOrderByCreatedAtAsc(UUID requestId);
    List<UUID> findBankAccountIds(UUID requestId);
    Optional<BloodBankRequestAssignment> findByAssignmentIdAndBloodBankProfile_Id(UUID assignmentId, UUID bankProfileId);
    Optional<AssignmentRequestReference> findReferenceForBank(UUID assignmentId, UUID bankProfileId);
    boolean existsByBloodRequest_IdAndBloodBankProfile_Id(UUID requestId, UUID bankProfileId);
    int transition(UUID assignmentId, UUID bankProfileId, BloodBankRequestAssignmentStatus fromStatus,
                   BloodBankRequestAssignmentStatus toStatus, Instant respondedAt, Instant closedAt,
                   Instant fulfilledAt, Instant updatedAt, long version);
    int closeForCancellation(UUID assignmentId, BloodBankRequestAssignmentStatus fromStatus,
                             BloodBankRequestAssignmentStatus toStatus, Instant respondedAt, Instant closedAt,
                             Instant fulfilledAt, Instant updatedAt, long version);
    long countByBloodRequest_Id(UUID requestId);
    long count();

    record AssignmentRequestReference(UUID assignmentId, UUID requestId) {}
}
